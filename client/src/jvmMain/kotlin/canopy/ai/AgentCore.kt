// AgentCore.kt —— agent 工具循环（≤4 轮；deepin AgentCore 的 Kotlin 对位）。
//
// 【单一来源红线】必填参数只从「已发给模型的那份」工具定义取（requiredParamsByTool）。
// 【取消】逐轮检查 + 工具执行中切片响应（stopAI 真杀引擎子进程）。

package canopy.ai

import canopy.engine.Engine
import canopy.engine.DocsPayload
import canopy.engine.JournalPayload
import canopy.engine.MilestoneList
import canopy.engine.UpdateReceipt
import canopy.engine.GitOpResponse
import canopy.engine.MilestoneActionReceipt
import canopy.engine.EngineLocator
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.atomic.AtomicInteger

class AgentCore(
    private val engineBin: String,
    private val backendFactory: (AIConfig) -> AgentBackend = { KoogAgentBackend(engineBin, it) },
) {

    companion object {
        const val CONTEXT_BUDGET = 9000
        const val TOOL_CONTEXT_BUDGET = 8000
        const val TOOL_OUTPUT_CLIP = 16000
        const val MAX_ROUNDS = 4
    }

    /** 引擎 tools --json → 工具定义 + 必填校验唯一来源（params "a,b,c" 全 string 必填）。 */
    suspend fun loadToolManifest(engine: Engine): Pair<List<ToolDef>, Map<String, String>> {
        // 引擎 tools --json 原文（进系统提示词）；探活失败的清单按空处理（同款守卫）
        val raw = try { engine.tools() } catch (e: Exception) { "" }
        val defs = mutableListOf<ToolDef>()
        val paramsByTool = mutableMapOf<String, String>()
        try {
            val obj = Json.parseToJsonElement(raw).jsonObject
            val tools = obj["tools"]?.jsonArray ?: return emptyList<ToolDef>() to paramsByTool
            tools.forEach { t ->
                val o = t.jsonObject
                val name = o["name"]?.toString()?.trim('"') ?: return@forEach
                val desc = o["description"]?.toString()?.trim('"') ?: ""
                val params = o["params"]?.toString()?.trim('"') ?: ""
                val required = params.split(',').map { it.trim() }
                    .filter { it.isNotBlank() && !it.contains('(') }
                defs += ToolDef(name, desc, required)
                paramsByTool[name] = buildJsonObject {
                    put("type", "object")
                    put("required", kotlinx.serialization.json.JsonArray(required.map { kotlinx.serialization.json.JsonPrimitive(it) }))
                }.toString()
            }
        } catch (_: Exception) { /* 清单解析失败 → 空清单不崩（引擎侧同款守卫） */ }
        return defs to paramsByTool
    }

    /** 必填校验在执行点内部（NC31 收口）。 */
    private fun missingArgs(paramsByTool: Map<String, String>, name: String, argsJson: String): List<String> {
        val required = paramsByTool[name]?.let {
            Json.parseToJsonElement(it).jsonObject["required"]?.toString()
                ?.trim('[', ']')?.split(',')?.map { s -> s.trim('"') } ?: emptyList()
        } ?: emptyList()
        val obj = try { Json.parseToJsonElement(argsJson.ifBlank { "{}" }).jsonObject } catch (_: Exception) { return required }
        return required.filter { obj[it] == null || obj[it].toString() == "null" || obj[it].toString() == "\"\"" }
    }

    /** 单工具执行（本机 CLI 子进程）。返回 (ok, 结果文本)。suspend：内部走 Engine 的 IO 挂起。 */
    suspend fun executeTool(engine: Engine, name: String, argsJson: String, paramsByTool: Map<String, String>): Pair<Boolean, String> {
        val absent = missingArgs(paramsByTool, name, argsJson)
        if (absent.isNotEmpty()) {
            return Pair(false, "工具 $name 缺必填参数：${absent.joinToString("、")}。请补齐后重试。")
        }
        val obj = try { Json.parseToJsonElement(argsJson.ifBlank { "{}" }).jsonObject } catch (_: Exception) { kotlinx.serialization.json.JsonObject(emptyMap()) }
        fun arg(key: String) = obj[key]?.toString()?.trim('"') ?: ""
        val clipped: (String) -> String = { out ->
            if (out.length > TOOL_OUTPUT_CLIP) out.take(TOOL_OUTPUT_CLIP) +
                "\n\n（客户端在此处截断：原始 ${out.length} 字符，只保留前 $TOOL_OUTPUT_CLIP 字符。）" else out
        }
        return try {
            when (name) {
                "get_group_context" -> {
                    val (rc, out) = EngineLocator.run(engineBin, listOf("context", "--budget", "$TOOL_CONTEXT_BUDGET", "--json"), 60)
                    Pair(rc == 0, clipped(if (rc == 0) out else "引擎退出码 $rc"))
                }
                "get_project_context" -> {
                    val (rc, out) = EngineLocator.run(engineBin, listOf("context", arg("name"), "--budget", "$TOOL_CONTEXT_BUDGET", "--json"), 60)
                    Pair(rc == 0, clipped(if (rc == 0) out else "引擎退出码 $rc"))
                }
                "get_project_docs" -> {
                    val r = engine.docs(arg("name"))
                    Pair(true, clipped(Json.encodeToString(DocsPayload.serializer(), r)))
                }
                "get_journal" -> {
                    val r = engine.journal(arg("name"))
                    Pair(true, clipped(Json.encodeToString(JournalPayload.serializer(), r)))
                }
                "get_milestones" -> {
                    val r = engine.milestoneList()
                    Pair(true, clipped(Json.encodeToString(MilestoneList.serializer(), r)))
                }
                "run_shallow_update" -> {
                    val r = engine.update(arg("name"), deep = false)
                    Pair(true, clipped(Json.encodeToString(UpdateReceipt.serializer(), r)))
                }
                "run_deep_update" -> {
                    val r = engine.update(arg("name"), deep = true)
                    Pair(true, clipped(Json.encodeToString(UpdateReceipt.serializer(), r)))
                }
                "git_commit" -> {
                    val r = engine.gitOp("commit", arg("name"), arg("message"))
                    Pair(true, clipped(Json.encodeToString(GitOpResponse.serializer(), r)))
                }
                "git_pull_push" -> {
                    val op = arg("op").ifBlank { "pull" }
                    if (op != "pull" && op != "push") {
                        Pair(false, "git_pull_push 的 op 只支持 pull|push，收到：「$op」。已拒绝执行。")
                    } else {
                        val r = engine.gitOp(op, arg("name"))
                        Pair(true, clipped(Json.encodeToString(GitOpResponse.serializer(), r)))
                    }
                }
                "milestone_done" -> {
                    val r = engine.milestoneAction(arg("project"), arg("name"), "done")
                    Pair(true, clipped(Json.encodeToString(MilestoneActionReceipt.serializer(), r)))
                }
                else -> Pair(false, "未知工具：$name")
            }
        } catch (e: Exception) {
            Pair(false, "工具执行失败：${e.message}")
        }
    }

    @Volatile private var activeBackend: AgentBackend? = null

    /** 停止当前 agent：关闭 MCP 子进程；Koog 的 LLM 请求由调用方协程取消。 */
    fun cancel() {
        activeBackend?.close()
    }

    /** 完整 agent 循环由 Koog 承担；这里只做 UI 历史与取消 flag 的适配。 */
    suspend fun run(
        engine: Engine,
        question: String,
        history: List<ChatMessage>,
        targetLabel: String,
        cfg: AIConfig,
        cancelled: AtomicInteger? = null,
        sink: AiEventSink? = null,
        onEvent: ((String) -> Unit)? = null,
    ): Pair<List<ChatMessage>, String> {
        if (cancelled?.get() == 1) return history to "AI 请求已取消。"
        val backend = backendFactory(cfg)
        activeBackend = backend
        return try {
            val task = AgentTask(
                prompt = question,
                system = "范围：$targetLabel。只依据引擎事实回答，不编造项目状态。",
                target = targetLabel,
            )
            val result = if (sink != null) {
                backend.runTyped(task, sink)
            } else {
                backend.run(task, onEvent ?: {})
            }
            val convo = history + ChatMessage.makeUser(question)
            if (result.ok) {
                (convo + ChatMessage.makeAssistant(result.text)) to ""
            } else {
                convo to (result.error ?: "Agent 执行失败")
            }
        } finally {
            activeBackend = null
            backend.close()
        }
    }
}
