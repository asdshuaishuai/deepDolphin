// McpClient.kt —— Cambium MCP(stdio) 的最小宿主。
//
// 【为什么自己写薄客户端】引擎已提供唯一工具注册表与 MCP 服务器；客户端要做的是把
// tools/list / tools/call 原样接进来，不再按工具名写第二套 dispatch。这里只处理 JSON-RPC
// 帧、超时、stderr 诊断与进程树取消，不理解任何业务工具。
package canopy.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.OutputStreamWriter
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

data class McpTool(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
    val deprecated: Boolean = false,
    val replacedBy: String? = null,
)

data class McpToolResult(
    val isError: Boolean,
    val text: String,
    val structuredContent: JsonObject? = null,
)

class McpException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** stdin/stdout 单行 JSON-RPC；日志只走 stderr，绝不污染协议帧。 */
class McpClient(command: List<String>) : Closeable {
    private val process = ProcessBuilder(command)
        .redirectErrorStream(false)
        .start()
    private val writer: BufferedWriter = process.outputStream.writer(Charsets.UTF_8).buffered()
    private val reader: BufferedReader = process.inputStream.reader(Charsets.UTF_8).buffered()
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableFuture<JsonObject>>()
    private val stderr = StringBuilder()
    @Volatile private var closed = false

    private val stdoutPump = Thread({
        try {
            while (!closed) {
                val line = reader.readLine() ?: break
                if (line.isBlank()) continue
                val frame = try {
                    Json.parseToJsonElement(line).jsonObject
                } catch (_: Exception) {
                    continue // 宿主杂音不应打死协议；真正的缺帧由请求超时兜底
                }
                val id = frame["id"]?.let { it as? JsonPrimitive }?.content?.toIntOrNull()
                if (id != null) {
                    pending.remove(id)?.complete(frame)
                }
            }
        } catch (_: Exception) {
            // 进程关闭时 readLine 抛错是正常退出；请求方会从 isAlive/超时得到原因。
        } finally {
            pending.forEach { (_, future) ->
                future.completeExceptionally(McpException("MCP 服务器关闭了 stdout"))
            }
        }
    }, "canopy-mcp-stdout").apply { isDaemon = true; start() }

    private val stderrPump = Thread({
        try {
            val errReader = process.errorStream.reader(Charsets.UTF_8).buffered()
            val buf = CharArray(2048)
            while (!closed) {
                val n = errReader.read(buf)
                if (n < 0) break
                synchronized(stderr) {
                    stderr.append(buf, 0, n)
                    if (stderr.length > 16_384) stderr.delete(0, stderr.length - 16_384)
                }
            }
        } catch (_: Exception) {
            // 同 stdout：关闭时的读异常不是协议错误。
        }
    }, "canopy-mcp-stderr").apply { isDaemon = true; start() }

    init {
        if (!process.isAlive) {
            throw McpException("MCP 服务器启动失败：${diagnostics()}")
        }
    }

    suspend fun initialize(): JsonObject = request(
        "initialize",
        buildJsonObject {
            put("protocolVersion", "2024-11-05")
            put("capabilities", JsonObject(emptyMap()))
            put("clientInfo", buildJsonObject {
                put("name", "Canopy")
                put("version", "0.1.0")
            })
        },
    ).also {
        notify(
            "notifications/initialized",
            buildJsonObject { },
        )
    }

    suspend fun listTools(): List<McpTool> {
        val result = request("tools/list", buildJsonObject { })["result"]?.jsonObject
            ?: throw McpException("MCP tools/list 缺 result")
        return result["tools"]?.jsonArray.orEmpty().mapNotNull { raw ->
            val o = raw.jsonObject
            val name = o["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            McpTool(
                name = name,
                description = o["description"]?.jsonPrimitive?.content ?: "",
                inputSchema = o["inputSchema"]?.jsonObject ?: JsonObject(emptyMap()),
                deprecated = o["deprecated"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false,
                replacedBy = o["replacedBy"]?.jsonPrimitive?.content,
            )
        }
    }

    suspend fun callTool(name: String, arguments: JsonObject): McpToolResult {
        val frame = request(
            "tools/call",
            buildJsonObject {
                put("name", name)
                put("arguments", arguments)
            },
        )
        val rpcError = frame["error"]
        if (rpcError != null) throw McpException("MCP tools/call 失败：${rpcError.jsonObject["message"]?.jsonPrimitive?.content ?: rpcError}")
        val result = frame["result"]?.jsonObject ?: throw McpException("MCP tools/call 缺 result")
        val text = result["content"]?.jsonArray.orEmpty().mapNotNull { raw ->
            val item = raw.jsonObject
            if (item["type"]?.jsonPrimitive?.content == "text") item["text"]?.jsonPrimitive?.content else null
        }.joinToString("\n")
        return McpToolResult(
            isError = result["isError"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false,
            text = text,
            structuredContent = result["structuredContent"]?.jsonObject,
        )
    }

    private suspend fun request(method: String, params: JsonObject, timeoutMs: Long = 120_000): JsonObject =
        withContext(Dispatchers.IO) {
            val id = nextId.getAndIncrement()
            val future = CompletableFuture<JsonObject>()
            pending[id] = future
            try {
                synchronized(writer) {
                    writer.write(buildJsonObject {
                        put("jsonrpc", "2.0")
                        put("id", id)
                        put("method", method)
                        put("params", params)
                    }.toString())
                    writer.newLine()
                    writer.flush()
                }
                future.get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                throw McpException("MCP $method 超时（${timeoutMs}ms）", e)
            } catch (e: Exception) {
                throw McpException("MCP $method 失败：${e.message}；${diagnostics()}", e)
            } finally {
                pending.remove(id)
            }
        }

    private suspend fun notify(method: String, params: JsonObject) = withContext(Dispatchers.IO) {
        synchronized(writer) {
            writer.write(buildJsonObject {
                put("jsonrpc", "2.0")
                put("method", method)
                put("params", params)
            }.toString())
            writer.newLine()
            writer.flush()
        }
    }

    private fun diagnostics(): String = synchronized(stderr) {
        stderr.toString().trim().takeLast(2000)
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { writer.close() }
        process.descendants().forEach { it.destroyForcibly() }
        process.destroyForcibly()
        runCatching { process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS) }
        pending.forEach { (_, future) -> future.completeExceptionally(McpException("MCP 客户端已关闭")) }
    }
}
