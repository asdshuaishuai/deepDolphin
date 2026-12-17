// AgentBackend.kt —— 内置 Koog 与系统 agent 的共同执行契约。
//
// 【为什么有这一层】UI 只提交「目标仓库 + 任务 + 上下文」，不关心模型循环、工具分发或
// 外部 agent 的进程协议。后端可替换，才能让系统已安装 agent 代替内置 AI，而不改业务流程。
package canopy.ai

data class AgentTask(
    val prompt: String,
    val system: String = "",
    val target: String? = null,
)

data class AgentResult(
    val text: String = "",
    val error: String? = null,
) {
    val ok: Boolean get() = error == null
}

interface AgentBackend : AutoCloseable {
    val id: String
    suspend fun run(task: AgentTask, onEvent: (String) -> Unit = {}): AgentResult
    suspend fun cancel()
}
