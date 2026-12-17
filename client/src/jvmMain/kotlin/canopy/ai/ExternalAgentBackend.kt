// ExternalAgentBackend.kt —— 把系统已安装 agent 当作 Canopy 的可替换执行后端。
//
// 【安全边界】argv 数组、prompt 走 stdin、默认 plan/read-only；不支持只读模式的 agent
// 不允许静默执行。API key 不传给外部 agent——它使用自己的登录态。
package canopy.ai

import canopy.agent.AgentCapability
import canopy.agent.SystemAgent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.TimeUnit

class ExternalAgentBackend(
    private val agent: SystemAgent,
    private val allowWrites: Boolean = false,
) : AgentBackend {
    override val id: String = "system:${agent.id}"
    @Volatile private var process: Process? = null

    override suspend fun runTyped(task: AgentTask, sink: AiEventSink): AgentResult {
        sink.emit(
            AiEvent(
                AiEventKind.PROGRESS,
                "${agent.displayName} 启动",
                detail = if (allowWrites) "允许写操作" else "plan/read-only",
                backend = id,
            ),
        )
        if (!allowWrites && AgentCapability.PLAN !in agent.capabilities) {
            return AgentResult(error = "${agent.displayName} 不支持可验证的 plan/read-only 模式；请先在设置里显式允许写操作，或改用内置 Koog。")
        }
        val prompt = buildString {
            if (task.system.isNotBlank()) append(task.system.trim()).append("\n\n")
            if (!allowWrites) append("只读计划模式：不要修改文件、不要执行写操作；只分析并报告。\n\n")
            append(task.prompt)
        }
        return withContext(Dispatchers.IO) {
            runInterruptible {
                val argv = argv(agent, allowWrites)
                val p = ProcessBuilder(argv).redirectErrorStream(false).start()
                process = p
                try {
                    p.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(prompt); it.flush() }
                    val stdout = StringBuilder()
                    val lines = ArrayList<String>()
                    p.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isBlank()) continue
                            lines += line
                            if (lines.size > 20_000) lines.removeAt(0)
                            val text = extractText(line)
                            if (text.isNotBlank()) {
                                stdout.append(text)
                                if (!stdout.endsWith("\n")) stdout.append('\n')
                            }
                            sink.emit(externalEvent(line))
                        }
                    }
                    val stderr = p.errorStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val rc = p.waitFor()
                    if (rc != 0) {
                        val message = "${agent.displayName} 退出码 $rc：${stderr.trim().takeLast(2000)}"
                        sink.emit(AiEvent(AiEventKind.ERROR, message))
                        AgentResult(error = message)
                    } else {
                        AgentResult(text = stdout.toString().trim())
                    }
                } finally {
                    process = null
                    p.descendants().forEach { it.destroyForcibly() }
                    p.destroyForcibly()
                }
            }
        }
    }

    override suspend fun cancel() {
        process?.let { p ->
            p.descendants().forEach { it.destroyForcibly() }
            p.destroyForcibly()
        }
    }

    override fun close() {
        process?.destroyForcibly()
    }

    private fun argv(agent: SystemAgent, allowWrites: Boolean): List<String> = when (agent.id) {
        "claude-code" -> buildList {
            add(agent.executable.absolutePath); add("-p"); add("--output-format"); add("stream-json"); add("--verbose")
            if (!allowWrites) { add("--permission-mode"); add("plan") }
        }
        "codex" -> buildList {
            add(agent.executable.absolutePath); add("exec"); add("--json")
            if (!allowWrites) add("--sandbox"); add("read-only")
        }
        "opencode" -> buildList {
            add(agent.executable.absolutePath); add("run"); add("--format"); add("json")
        }
        "cline" -> buildList {
            add(agent.executable.absolutePath); add("--json")
            if (!allowWrites) { add("--plan"); add("--auto-approve"); add("false") }
        }
        "command-code" -> buildList {
            add(agent.executable.absolutePath); add("--json")
            if (!allowWrites) { add("--plan"); add("--auto-approve"); add("false") }
        }
        else -> buildList {
            add(agent.executable.absolutePath); add("--output-format"); add("json")
        }
    }
}

/** 把外部 agent 的 NDJSON 行映射为统一事件；无法识别时只作为进度，不冒充回答。 */
internal fun externalEvent(line: String): AiEvent {
    val root = try { Json.parseToJsonElement(line).jsonObject } catch (_: Exception) { null }
    val type = root?.get("type")?.jsonPrimitive?.content.orEmpty()
    val tool = root?.get("name")?.jsonPrimitive?.content
        ?: root?.get("tool")?.jsonPrimitive?.content
        ?: (root?.get("tool") as? JsonObject)?.get("name")?.jsonPrimitive?.content
    val kind = when (type) {
        "tool", "tool_use" -> AiEventKind.TOOL_STARTED
        "tool_result" -> AiEventKind.TOOL_FINISHED
        "error", "failed" -> AiEventKind.ERROR
        "cancelled", "canceled" -> AiEventKind.CANCELLED
        else -> AiEventKind.PROGRESS
    }
    return AiEvent(kind, line.take(500), toolName = tool)
}

/** 从常见 NDJSON 宿主事件里取最终文本；无法识别的事件只作为进度，不冒充答案。 */
internal fun extractText(line: String): String {
    val root = try { Json.parseToJsonElement(line).jsonObject } catch (_: Exception) { return "" }
    val type = root["type"]?.jsonPrimitive?.content.orEmpty()
    if (type in setOf("system", "status", "progress", "tool", "tool_use", "tool_result")) return ""
    for (key in listOf("result", "text", "content", "message", "delta")) {
        val value = root[key] ?: continue
        val direct = (value as? kotlinx.serialization.json.JsonPrimitive)?.content
        if (!direct.isNullOrBlank()) return direct
        if (value is JsonObject) {
            value["text"]?.jsonPrimitive?.content?.let { return it }
            value["content"]?.jsonPrimitive?.content?.let { return it }
        }
        if (value is kotlinx.serialization.json.JsonArray) {
            val joined = value.mapNotNull { item ->
                val o = item as? JsonObject ?: return@mapNotNull null
                o["text"]?.jsonPrimitive?.content
            }.joinToString("\n")
            if (joined.isNotBlank()) return joined
        }
    }
    return ""
}
