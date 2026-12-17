// GraphAgentController.kt —— 代码图谱/架构图的上下文 agent 控制器。
//
// 【为什么在 UI 层】它读设置、调用 agent 后端、回读产物；判定仍留在 Engine / GraphPageModel。
// 客户端不拼生成管线，只把引擎 skill graph 的 playbook 原样播种给 agent。
package canopy.ui

import canopy.ai.AgentBackend
import canopy.ai.AgentTask
import canopy.ai.AIConfig
import canopy.ai.AiEvent
import canopy.ai.AiEventKind
import canopy.ai.AiEventSink
import canopy.ai.AiOperationKind
import canopy.ai.AiOperationStatus
import canopy.agent.discoverSystemAgents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class GraphAgentController(
    private val model: AppModel,
    private val kind: GraphKind,
    private val project: String,
) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var events by mutableStateOf<List<String>>(emptyList())
        private set
    var lastResult by mutableStateOf<String?>(null)
        private set
    @Volatile private var activeBackend: AgentBackend? = null

    suspend fun generate(confidenceEvaluation: Boolean) {
        if (busy) return
        busy = true
        model.beginGraphGeneration(kind, project)
        error = null
        events = emptyList()
        lastResult = null
        val operationId = model.aiOperations.begin(
            if (kind == GraphKind.INDEX) AiOperationKind.CODEGRAPH else AiOperationKind.ARCHITECTURE,
            project,
            if (kind == GraphKind.INDEX) "代码图谱" else "架构图",
        )
        var finalStatus = AiOperationStatus.RUNNING
        var finalMessage = "图谱 agent 执行中"
        var finalDetail: String? = null
        val job = currentCoroutineContext().job
        try {
            val target = if (kind == GraphKind.INDEX) "codegraph" else "architecture"
            val playbook = model.engine.skillGraph(target, confidenceEvaluation)
            val saved = ConfStore.readAi()
            val key = withContext(Dispatchers.IO) { SecretStore.loadKey(SecretStore.keyIdentity(saved)) } ?: ""
            val cfg = AIConfig(saved.providerID, saved.model, saved.baseURL, key, saved.apiFormat, saved.customEndpoint)
            val agents = withContext(Dispatchers.IO) { discoverSystemAgents().agents }
            val backend = UiAgentBackend.create(model.engine.bin, cfg, agents)
            activeBackend = backend
            try {
                val prompt = graphAgentPrompt(playbook, project, kind, confidenceEvaluation)
                val result = backend.runTyped(
                    AgentTask(
                        prompt = prompt,
                        system = "你是 Canopy 图谱生成 agent。严格按引擎 playbook 调用工具；只依据引擎回执报告事实。",
                        target = project,
                    ),
                    AiEventSink { event ->
                        events = (events + event.message).takeLast(200)
                        model.aiOperations.record(operationId, event)
                    },
                )
                if (result.ok) {
                    lastResult = result.text
                    finalStatus = AiOperationStatus.SUCCEEDED
                    finalMessage = "图谱 agent 完成"
                    finalDetail = result.text
                } else {
                    val failure = result.error ?: "图谱 agent 执行失败"
                    error = failure
                    finalStatus = AiOperationStatus.FAILED
                    finalMessage = failure
                    finalDetail = failure
                }
            } finally {
                activeBackend = null
                backend.close()
            }
        } catch (e: Exception) {
            val failure = if (job.isCancelled) "图谱生成已取消" else "图谱 agent 执行失败：${e.message}"
            error = failure
            finalStatus = if (job.isCancelled) AiOperationStatus.CANCELLED else AiOperationStatus.FAILED
            finalMessage = failure
            finalDetail = failure
            model.aiOperations.record(operationId, AiEvent(if (job.isCancelled) AiEventKind.CANCELLED else AiEventKind.ERROR, failure))
        } finally {
            model.aiOperations.finish(operationId, finalStatus, finalMessage, finalDetail)
            busy = false
            model.endGraphGeneration()
        }
    }

    fun cancel() {
        activeBackend?.close()
    }
}

internal fun graphAgentPrompt(playbook: String, project: String, kind: GraphKind, confidenceEvaluation: Boolean): String =
    buildString {
        append(playbook.trim())
        append("\n\n目标仓库：")
        append(project)
        append("\n本次模式：")
        append(
            if (kind == GraphKind.INDEX && confidenceEvaluation) {
                "代码图谱 + 置信度评估（置信度 + OCR + 补丁）"
            } else if (kind == GraphKind.INDEX) {
                "基础代码图谱（index-only）"
            } else {
                "独立架构图"
            },
        )
        append("\n完成后报告产物路径、版本与治理信号。")
    }
