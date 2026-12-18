// AcpAgentBackend.kt —— 把 ACP Agent 接进 Canopy 的统一 AgentBackend 执行契约。
//
// 【协议】stdio JSON-RPC 2.0（NDJSON）：initialize → session/new → session/prompt。
// session/update 通知映射为进度 / 工具事件；session/request_permission 按权限策略应答：
//   · 只读（默认）：挑 reject 选项或 cancelled，绝不自动批准写入；
//   · 每次询问：挂到 AcpPermissionCenter，由任务画布上的确认卡片决定；
//   · 允许写操作：仅此时自动挑 allow 选项。
// 客户端不声明 fs / terminal 能力，也不把 API Key 传给 ACP Agent（它用自己的登录态）。
// 单个任务结束时立即终止子进程；close / cancel 会强制清理整棵进程树。

package canopy.ai

import canopy.agent.AcpAgentInfo
import canopy.agent.AcpAgentSpec
import canopy.agent.AcpInitializeInfo
import canopy.agent.AcpPermissionCenter
import canopy.agent.AcpPermissionMode
import canopy.agent.AcpPermissionOption
import canopy.agent.AcpStatus
import canopy.agent.PendingPermission
import canopy.agent.choosePermissionOption
import canopy.agent.sessionErrorStatus
import canopy.engine.Engine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

class AcpRpcException(message: String) : Exception(message)

class AcpAgentBackend(
    private val engineBin: String,
    private val spec: AcpAgentSpec,
    private val info: AcpAgentInfo,
    private val permissionMode: AcpPermissionMode = AcpPermissionMode.READ_ONLY,
) : AgentBackend {
    override val id: String = "acp:${spec.id}"
    @Volatile private var process: Process? = null
    @Volatile private var connection: AcpConnection? = null

    override suspend fun runTyped(task: AgentTask, sink: AiEventSink): AgentResult {
        if (info.status != AcpStatus.READY || info.executablePath.isNullOrBlank()) {
            return AgentResult(error = "${spec.displayName} 不可用：${info.detail.ifBlank { info.status.name.lowercase() }}")
        }
        return withContext(Dispatchers.IO) {
            val cwd = resolveCwd(task.target)
            val exe = info.executablePath
            val argv = listOf(exe) + spec.args
            val p = try {
                val pb = ProcessBuilder(argv).directory(cwd)
                if (spec.extraEnv.isNotEmpty()) pb.environment().putAll(spec.extraEnv)
                pb.start()
            } catch (e: Exception) {
                return@withContext AgentResult(error = "无法启动 ${spec.displayName}：${e.message ?: e.javaClass.simpleName}")
            }
            process = p
            val conn = AcpConnection(p, sink, id, spec.displayName, spec.id, permissionMode)
            connection = conn
            sink.emit(
                AiEvent(
                    AiEventKind.PROGRESS,
                    "${spec.displayName} 启动（ACP）",
                    detail = "权限策略：${permissionMode.wire}",
                    backend = id,
                ),
            )
            try {
                val initResp = conn.request(
                    "initialize",
                    buildJsonObject {
                        put("protocolVersion", 1)
                        put("clientCapabilities", buildJsonObject {
                            put("fs", buildJsonObject { put("readTextFile", false); put("writeTextFile", false) })
                            put("terminal", false)
                        })
                    },
                    timeoutMs = 15_000,
                )
                val init = AcpInitializeInfo.parse(initResp)
                if (init.protocolVersion != null && init.protocolVersion != 1) {
                    sink.emit(AiEvent(AiEventKind.PROGRESS, "ACP 协议版本 ${init.protocolVersion}，按 v1 兼容处理", backend = id))
                }
                val sessionResp = conn.request(
                    "session/new",
                    buildJsonObject {
                        put("cwd", cwd.absolutePath)
                        put("mcpServers", buildJsonArray { })
                    },
                    timeoutMs = 15_000,
                )
                val sessionId = (sessionResp["sessionId"] as? JsonPrimitive)?.content.orEmpty()
                if (sessionId.isBlank()) {
                    return@withContext AgentResult(error = "${spec.displayName} 的 session/new 未返回 sessionId")
                }
                val prompt = buildPrompt(task)
                conn.request(
                    "session/prompt",
                    buildJsonObject {
                        put("sessionId", sessionId)
                        put("prompt", buildJsonArray {
                            add(buildJsonObject { put("type", "text"); put("text", prompt) })
                        })
                    },
                    timeoutMs = null,
                )
                val text = conn.answerText().trim()
                sink.emit(AiEvent(AiEventKind.PROGRESS, "${spec.displayName} 结束", backend = id))
                if (text.isBlank()) {
                    AgentResult(error = "${spec.displayName} 结束但未返回文本")
                } else {
                    AgentResult(text = text)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message ?: e.javaClass.simpleName
                val extra = conn.stderrTail()
                sink.emit(AiEvent(AiEventKind.ERROR, message, detail = extra.takeIf { it.isNotBlank() }, backend = id))
                AgentResult(error = "${spec.displayName}：$message" + if (extra.isNotBlank()) "（${extra.take(300)}）" else "")
            } finally {
                if (AcpPermissionCenter.pending.value?.agentId == spec.id) AcpPermissionCenter.respond(null)
                runCatching { conn.close() }
                connection = null
                process = null
                runCatching { p.descendants().forEach { it.destroyForcibly() } }
                runCatching { p.destroyForcibly() }
            }
        }
    }

    private suspend fun resolveCwd(target: String?): File {
        val home = File(System.getProperty("user.home"))
        if (target.isNullOrBlank()) return home
        return try {
            val env = Engine(engineBin).status(target)
            val path = env.projects.firstOrNull { it.name == target }?.path
            path?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isDirectory } ?: home
        } catch (_: Exception) {
            home
        }
    }

    private fun buildPrompt(task: AgentTask): String = buildString {
        if (task.system.isNotBlank()) append(task.system.trim()).append("\n\n")
        if (permissionMode == AcpPermissionMode.READ_ONLY) {
            append("权限为只读：不要修改文件或执行写操作；只分析并报告。\n\n")
        }
        if (!task.target.isNullOrBlank()) append("目标仓库：${task.target}\n\n")
        append(task.prompt)
    }

    override suspend fun cancel() {
        if (AcpPermissionCenter.pending.value?.agentId == spec.id) AcpPermissionCenter.respond(null)
        connection?.close()
        process?.let { p ->
            runCatching { p.descendants().forEach { it.destroyForcibly() } }
            runCatching { p.destroyForcibly() }
        }
    }

    override fun close() {
        if (AcpPermissionCenter.pending.value?.agentId == spec.id) AcpPermissionCenter.respond(null)
        connection?.close()
        runCatching { process?.destroyForcibly() }
        process = null
    }
}

/** 选中 ACP Agent 但运行时不可用时的降级：先把原因写进 AI 事件，再委托内置默认执行器（不静默回退）。 */
class NoteFallbackBackend(
    private val delegate: AgentBackend,
    private val note: String,
) : AgentBackend {
    override val id: String = "fallback:${delegate.id}"
    override suspend fun runTyped(task: AgentTask, sink: AiEventSink): AgentResult {
        sink.emit(AiEvent(AiEventKind.PROGRESS, note))
        return delegate.runTyped(task, sink)
    }
    override suspend fun cancel() = delegate.cancel()
    override fun close() = delegate.close()
}

/** 单任务一条 ACP stdio 连接：读取线程分发响应 / 通知 / 反向请求。 */
internal class AcpConnection(
    private val process: Process,
    private val sink: AiEventSink,
    private val backendId: String,
    private val agentName: String,
    private val agentId: String,
    private val permissionMode: AcpPermissionMode,
) : AutoCloseable {
    private val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
    private val writeLock = Any()
    private val ids = AtomicInteger(0)
    private val pending = ConcurrentHashMap<Int, CompletableFuture<JsonObject>>()
    private val answer = StringBuilder()
    private val answerLock = Any()
    private val stderr = StringBuilder()
    private val stderrLock = Any()
    @Volatile private var closed = false

    init {
        Thread({ readLoop() }, "acp-read-$agentId").apply { isDaemon = true; start() }
        Thread({ drainStderr() }, "acp-err-$agentId").apply { isDaemon = true; start() }
    }

    fun request(method: String, params: JsonObject, timeoutMs: Long?): JsonObject {
        if (closed) throw AcpRpcException("$agentName 已退出")
        val id = ids.incrementAndGet()
        val future = CompletableFuture<JsonObject>()
        pending[id] = future
        try {
            send(buildJsonObject {
                put("jsonrpc", "2.0"); put("id", id); put("method", method); put("params", params)
            })
        } catch (e: Exception) {
            pending.remove(id)
            throw AcpRpcException("写入 $method 失败：${e.message ?: e.javaClass.simpleName}")
        }
        try {
            return if (timeoutMs == null) future.get()
            else future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: ExecutionException) {
            throw AcpRpcException(e.cause?.message ?: "$method 失败")
        } catch (e: TimeoutException) {
            throw AcpRpcException("$method 超时（${timeoutMs}ms）")
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw AcpRpcException("$method 被中断")
        } finally {
            pending.remove(id)
        }
    }

    fun answerText(): String = synchronized(answerLock) { answer.toString() }

    fun stderrTail(): String = synchronized(stderrLock) { stderr.toString().trim().takeLast(400) }

    private fun send(obj: JsonObject) {
        synchronized(writeLock) {
            writer.write(obj.toString())
            writer.newLine()
            writer.flush()
        }
    }

    private fun drainStderr() {
        try {
            process.errorStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val buf = CharArray(1024)
                while (true) {
                    val n = reader.read(buf)
                    if (n <= 0) break
                    synchronized(stderrLock) {
                        stderr.append(buf, 0, n)
                        if (stderr.length > 4_000) stderr.delete(0, stderr.length - 4_000)
                    }
                }
            }
        } catch (_: Exception) {
            // 进程结束时读流关闭属正常路径。
        }
    }

    private fun readLoop() {
        try {
            process.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) continue
                    val obj = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                    dispatch(obj)
                }
            }
        } catch (_: Exception) {
            // EOF / 进程被杀都走 finally 统一报错。
        } finally {
            closed = true
            val reason = stderrTail().ifBlank { "$agentName 已退出" }
            pending.values.forEach { it.completeExceptionally(AcpRpcException(reason.take(300))) }
            pending.clear()
        }
    }

    private fun dispatch(obj: JsonObject) {
        val id = (obj["id"] as? JsonPrimitive)?.content?.toIntOrNull()
        val method = (obj["method"] as? JsonPrimitive)?.content
        val hasResult = obj.containsKey("result")
        val hasError = obj.containsKey("error")
        if (id != null && (hasResult || hasError)) {
            val future = pending.remove(id) ?: return
            if (hasError) future.completeExceptionally(AcpRpcException(errorText(obj["error"])))
            else future.complete((obj["result"] as? JsonObject) ?: JsonObject(emptyMap()))
            return
        }
        when (method) {
            "session/update" -> handleUpdate(obj["params"] as? JsonObject)
            "session/request_permission" -> if (id != null) {
                Thread({ handlePermission(id, obj["params"] as? JsonObject) }, "acp-perm-$agentId")
                    .apply { isDaemon = true; start() }
            }
            else -> if (method != null && id != null) {
                // 其余 Agent→客户端请求在当前最小客户端能力下不支持，明确拒绝而非挂起。
                runCatching {
                    send(buildJsonObject {
                        put("jsonrpc", "2.0"); put("id", id)
                        put("error", buildJsonObject {
                            put("code", -32601); put("message", "Canopy does not expose $method")
                        })
                    })
                }
            }
        }
    }

    private fun errorText(el: JsonElement?): String {
        val o = el as? JsonObject
        val code = (o?.get("code") as? JsonPrimitive)?.content.orEmpty()
        val message = (o?.get("message") as? JsonPrimitive)?.content
            ?: (el as? JsonPrimitive)?.content
            ?: "ACP 错误"
        return if (code.isBlank()) message else "$message（$code）"
    }

    private fun handleUpdate(params: JsonObject?) {
        if (params == null) return
        val update = params["update"] as? JsonObject ?: return
        val kind = (update["sessionUpdate"] as? JsonPrimitive)?.content.orEmpty()
        when (kind) {
            "agent_message_chunk" -> {
                val text = contentText(update["content"])
                if (text.isNotBlank()) {
                    synchronized(answerLock) { answer.append(text) }
                    sink.emit(AiEvent(AiEventKind.ASSISTANT_TEXT, text, backend = backendId))
                }
            }
            "agent_thought_chunk" -> {
                val text = contentText(update["content"])
                if (text.isNotBlank()) sink.emit(AiEvent(AiEventKind.PROGRESS, text, backend = backendId))
            }
            "tool_call" -> {
                val title = (update["title"] as? JsonPrimitive)?.content
                    ?: (update["kind"] as? JsonPrimitive)?.content
                    ?: "工具调用"
                sink.emit(AiEvent(AiEventKind.TOOL_STARTED, title, toolName = (update["kind"] as? JsonPrimitive)?.content, backend = backendId))
            }
            "tool_call_update" -> {
                val title = (update["title"] as? JsonPrimitive)?.content ?: "工具调用"
                val status = (update["status"] as? JsonPrimitive)?.content.orEmpty()
                sink.emit(
                    AiEvent(
                        if (status == "completed" || status == "failed") AiEventKind.TOOL_FINISHED else AiEventKind.PROGRESS,
                        title,
                        detail = status.takeIf { it.isNotBlank() },
                        toolName = (update["kind"] as? JsonPrimitive)?.content,
                        backend = backendId,
                    ),
                )
            }
            "plan" -> sink.emit(AiEvent(AiEventKind.PROGRESS, "更新执行计划", backend = backendId))
            "current_mode_update" -> {
                val mode = (update["currentModeId"] as? JsonPrimitive)?.content.orEmpty()
                sink.emit(AiEvent(AiEventKind.PROGRESS, "当前模式：${mode.ifBlank { "?" }}", backend = backendId))
            }
            else -> sink.emit(AiEvent(AiEventKind.PROGRESS, kind.ifBlank { "ACP 更新" }, backend = backendId))
        }
    }

    private fun contentText(el: JsonElement?): String {
        fun one(e: JsonElement?): String {
            val o = e as? JsonObject ?: return ""
            return (o["text"] as? JsonPrimitive)?.content ?: ""
        }
        return when (el) {
            is JsonArray -> el.joinToString("") { one(it) }
            else -> one(el)
        }
    }

    private fun handlePermission(requestId: Int, params: JsonObject?) {
        val p = params ?: return
        val sessionId = (p["sessionId"] as? JsonPrimitive)?.content.orEmpty()
        val tool = p["toolCall"] as? JsonObject
        val title = (tool?.get("title") as? JsonPrimitive)?.content
            ?: (tool?.get("kind") as? JsonPrimitive)?.content
            ?: "工具调用"
        val toolKind = (tool?.get("kind") as? JsonPrimitive)?.content.orEmpty()
        val options = (p["options"] as? JsonArray)?.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val optionId = (o["optionId"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            AcpPermissionOption(
                optionId = optionId,
                name = (o["name"] as? JsonPrimitive)?.content.orEmpty(),
                kind = (o["kind"] as? JsonPrimitive)?.content.orEmpty(),
            )
        }.orEmpty()
        sink.emit(
            AiEvent(
                AiEventKind.PROGRESS,
                "$agentName 请求权限：$title",
                detail = if (toolKind.isBlank()) null else toolKind,
                backend = backendId,
            ),
        )
        val selected: String? = when (permissionMode) {
            AcpPermissionMode.ASK -> {
                val decision = AcpPermissionCenter.awaitDecision(
                    PendingPermission(agentId, agentName, sessionId, title, toolKind, options),
                )
                options.firstOrNull { it.optionId == decision }?.optionId
            }
            else -> choosePermissionOption(options, permissionMode)
        }
        val result = buildJsonObject {
            put("outcome", buildJsonObject {
                if (selected != null) {
                    put("outcome", "selected")
                    put("optionId", selected)
                } else {
                    put("outcome", "cancelled")
                }
            })
        }
        runCatching {
            send(buildJsonObject { put("jsonrpc", "2.0"); put("id", requestId); put("result", result) })
        }
    }

    override fun close() {
        closed = true
        runCatching { writer.close() }
        runCatching { process.descendants().forEach { it.destroyForcibly() } }
        runCatching { process.destroyForcibly() }
        val reason = "连接已关闭"
        pending.values.forEach { it.completeExceptionally(AcpRpcException(reason)) }
        pending.clear()
    }
}
