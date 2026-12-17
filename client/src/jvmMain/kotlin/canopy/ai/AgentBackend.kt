// AgentBackend.kt —— 内置 Koog 与系统 agent 的共同执行契约。
//
// 【为什么有这一层】UI 只提交「目标仓库 + 任务 + 上下文」，不关心模型循环、工具分发或
// 外部 agent 的进程协议。后端可替换，才能让系统已安装 agent 代替内置 AI，而不改业务流程。
package canopy.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

data class AgentTask(
    val prompt: String,
    val system: String = "",
    val target: String? = null,
    /** null = 引擎当前暴露的全部现行工具；非空 = 只给模型这些工具（写动作仍由引擎接管）。 */
    val allowedTools: Set<String>? = null,
)

data class AgentResult(
    val text: String = "",
    val error: String? = null,
) {
    val ok: Boolean get() = error == null
}

interface AgentBackend : AutoCloseable {
    val id: String

    /** 旧字符串回调保留兼容；新调用方用 typed sink 记录模型/工具事件。 */
    suspend fun run(task: AgentTask, onEvent: (String) -> Unit = {}): AgentResult =
        runTyped(task, AiEventSink { onEvent(it.message) })

    suspend fun runTyped(task: AgentTask, sink: AiEventSink): AgentResult
    suspend fun cancel()
}

/** 从 agent 文本里抽出第一个完整 JSON 对象；容忍 Markdown 代码围栏与前后说明。 */
internal fun extractJsonObject(text: String): String? {
    val start = text.indexOf('{')
    val end = text.lastIndexOf('}')
    if (start < 0 || end <= start) return null
    val candidate = text.substring(start, end + 1)
    return try {
        Json.parseToJsonElement(candidate).jsonObject
        candidate
    } catch (_: Exception) {
        null
    }
}
