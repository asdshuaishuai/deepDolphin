// KoogAgentBackend.kt —— 用 Koog 的 single-run agent 编排 Cambium MCP 工具。
//
// 【为什么不写第二套工具循环】singleRunStrategy 已实现「LLM → tools → LLM → … → final」；
// 客户端只把引擎 MCP 工具注册进 ToolRegistry。工具名、参数、执行结果全部来自引擎。
package canopy.ai

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.Tool
import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.agents.core.tools.ToolParameterDescriptor
import ai.koog.agents.core.tools.ToolParameterType
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.llms.MultiLLMPromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMProvider
import ai.koog.serialization.JSONObject
import ai.koog.serialization.typeToken
import canopy.agent.McpClient
import canopy.agent.McpTool
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class KoogAgentBackend(
    private val engineBin: String,
    private val cfg: AIConfig,
    private val mcpCommand: List<String> = listOf(engineBin, "mcp"),
) : AgentBackend {
    override val id: String = "koog"
    @Volatile private var activeMcp: McpClient? = null

    override suspend fun runTyped(task: AgentTask, sink: AiEventSink): AgentResult {
        sink.emit(
            AiEvent(
                AiEventKind.PROGRESS,
                "Koog agent 启动",
                detail = "目标：${task.target ?: "项目群"}",
                backend = id,
                provider = cfg.providerID,
                model = cfg.model,
            ),
        )
        if (cfg.providerID == "mock") {
            return AgentResult(error = "Koog 后端不接受 mock 通道；mock 只用于旧 AIEngine 单轮判据。")
        }
        var why = ""
        if (!cfg.isConfigured { why = it }) return AgentResult(error = "AI 未配置：$why")
        if (!urlAllowed(cfg.effectiveBaseURL())) {
            return AgentResult(error = "Base URL 不被允许（只放行 https 与精确回环）：${cfg.effectiveBaseURL()}")
        }
        val job = currentCoroutineContext().job
        return try {
            McpClient(mcpCommand).use { mcp ->
                activeMcp = mcp
                mcp.initialize()
                val tools = mcp.listTools().filter { tool ->
                    !tool.deprecated && (task.allowedTools == null || tool.name in task.allowedTools)
                }
                val registry = ToolRegistry {
                    tools.forEach { tool(it.toKoogTool(mcp, sink)) }
                }
                val executor = promptExecutor(cfg, sink)
                try {
                    val provider = when (cfg.apiFormat) {
                        ApiFormat.ANTHROPIC -> LLMProvider.Anthropic
                        ApiFormat.GEMINI -> LLMProvider.Google
                        ApiFormat.OLLAMA -> LLMProvider.Ollama
                        else -> LLMProvider.OpenAI
                    }
                    val modelId = cfg.model.ifBlank {
                        when (cfg.apiFormat) {
                            ApiFormat.ANTHROPIC -> "claude-sonnet-4-5"
                            ApiFormat.GEMINI -> "gemini-2.5-flash"
                            ApiFormat.OLLAMA -> "qwen3"
                            else -> "gpt-4o-mini"
                        }
                    }
                    val capabilities = buildList {
                        add(LLMCapability.Completion)
                        add(LLMCapability.Tools)
                        when (cfg.apiFormat) {
                            ApiFormat.OPENAI_RESPONSES -> add(LLMCapability.OpenAIEndpoint.Responses)
                            ApiFormat.OPENAI_CHAT -> add(LLMCapability.OpenAIEndpoint.Completions)
                            else -> Unit
                        }
                    }
                    val model = LLModel(provider, modelId, capabilities)
                    val system = buildString {
                        if (task.system.isNotBlank()) append(task.system.trim()).append("\n\n")
                        append("你是 Canopy 的内置 agent。只依据 Cambium 引擎工具返回的事实回答；工具没给的数据如实说不知道。")
                        append("需要定位代码时优先使用 index_*；需要生成代码图谱或架构图时严格遵循引擎 skill graph 的 playbook。")
                        task.target?.takeIf { it.isNotBlank() }?.let { append("目标仓库：$it。") }
                    }
                    val agent = AIAgent.builder()
                        .promptExecutor(executor)
                        .llmModel(model)
                        .toolRegistry(registry)
                        .systemPrompt(system)
                        .maxIterations(8)
                        .graphStrategy(singleRunStrategy(false))
                        .build()
                    try {
                        job.ensureActive()
                        val text = agent.run(task.prompt)
                        AgentResult(text = text)
                    } finally {
                        agent.close()
                    }
                } finally {
                    executor.close()
                }
            }
        } catch (e: Exception) {
            val message = if (job.isCancelled) "AI 请求已取消。" else "Agent 执行失败：${e.message}"
            sink.emit(AiEvent(if (job.isCancelled) AiEventKind.CANCELLED else AiEventKind.ERROR, message))
            AgentResult(error = message)
        } finally {
            activeMcp = null
        }
    }

    override suspend fun cancel() {
        activeMcp?.close()
    }

    override fun close() {
        activeMcp?.close()
    }
}

private fun promptExecutor(cfg: AIConfig, sink: AiEventSink): MultiLLMPromptExecutor {
    // 所有格式都走 Canopy 的 AIEngine：URL 策略、重定向禁用、错误脱敏只有一个出口。
    val client = when (cfg.apiFormat) {
        ApiFormat.OPENAI_CHAT -> EngineKoogClient(OpenAiCompatEngine(cfg), LLMProvider.OpenAI, sink)
        ApiFormat.OPENAI_RESPONSES -> EngineKoogClient(OpenAiResponsesEngine(cfg), LLMProvider.OpenAI, sink)
        ApiFormat.ANTHROPIC -> EngineKoogClient(AnthropicEngine(cfg), LLMProvider.Anthropic, sink)
        ApiFormat.GEMINI -> GeminiKoogClient(cfg, sink)
        ApiFormat.OLLAMA -> OllamaKoogClient(cfg, sink)
    }
    return MultiLLMPromptExecutor(client)
}

private fun McpTool.toKoogTool(mcp: McpClient, sink: AiEventSink): Tool<JSONObject, String> {
    val requiredNames = inputSchema["required"]?.jsonArray.orEmpty().mapNotNull { it.jsonPrimitive.content }
    val properties = inputSchema["properties"]?.jsonObject.orEmpty()
    val required = ArrayList<ToolParameterDescriptor>()
    val optional = ArrayList<ToolParameterDescriptor>()
    for ((name, raw) in properties) {
        val schema = raw.jsonObject
        val desc = schema["description"]?.jsonPrimitive?.content ?: name
        val type = when (schema["type"]?.jsonPrimitive?.content) {
            "integer", "number" -> ToolParameterType.Integer
            "boolean" -> ToolParameterType.Boolean
            "object" -> ToolParameterType.Object(emptyList(), emptyList(), true, ToolParameterType.String)
            "array" -> ToolParameterType.List(ToolParameterType.String)
            else -> ToolParameterType.String
        }
        val param = ToolParameterDescriptor(name, desc, type)
        if (name in requiredNames) required.add(param) else optional.add(param)
    }
    val descriptor = ToolDescriptor(name, description, required, optional)
    return object : Tool<JSONObject, String>(
        argsType = typeToken<JSONObject>(),
        resultType = typeToken<String>(),
        descriptor = descriptor,
    ) {
        override suspend fun execute(args: JSONObject): String {
            sink.emit(AiEvent(AiEventKind.TOOL_STARTED, "调用工具 $name", toolName = name))
            val json = Json.parseToJsonElement(args.toString()).jsonObject
            val result = mcp.callTool(name, json)
            sink.emit(
                AiEvent(
                    if (result.isError) AiEventKind.ERROR else AiEventKind.TOOL_FINISHED,
                    if (result.isError) "工具 $name 失败" else "工具 $name 完成",
                    detail = result.text,
                    toolName = name,
                ),
            )
            return if (result.isError) "工具 $name 执行失败：${result.text}" else result.text
        }
    }
}
