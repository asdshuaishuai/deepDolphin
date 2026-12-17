// GeminiKoogClient.kt —— 把 Canopy 的多协议通道适配成 Koog LLMClient。
// Gemini / Ollama 没有直接复用 Koog 的 provider client：这里只做消息形状转换，网络与协议仍由 AIEngine 单一拥有。
package canopy.ai

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.executor.clients.LLMClient
import ai.koog.prompt.executor.clients.LLMClientException
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.message.ResponseMetaInfo
import kotlinx.coroutines.flow.emptyFlow
import kotlin.time.Clock

open class EngineKoogClient(
    private val engine: AIEngine,
    private val provider: LLMProvider,
    private val sink: AiEventSink = AiEventSink {},
) : LLMClient() {
    override fun llmProvider(): LLMProvider = provider

    override suspend fun execute(
        prompt: Prompt,
        model: LLModel,
        tools: List<ToolDescriptor>,
    ): Message.Assistant {
        val system = prompt.messages.filter { it.role == Message.Role.System }.joinToString("\n") { it.textContent() }
        val messages = ArrayList<ChatMessage>()
        for (m in prompt.messages) {
            if (m.role == Message.Role.System) continue
            val calls = m.parts.filterIsInstance<MessagePart.Tool.Call>().map {
                ToolCall(id = it.id.orEmpty(), name = it.tool.orEmpty(), argsJson = it.args)
            }
            val results = m.parts.filterIsInstance<MessagePart.Tool.Result>()
            if (results.isEmpty()) {
                messages += ChatMessage(
                    role = if (m.role == Message.Role.Assistant) Role.assistant else Role.user,
                    text = m.textContent(),
                    toolCalls = calls,
                )
            } else {
                if (m.textContent().isNotBlank()) messages += ChatMessage(Role.user, m.textContent())
                results.forEach { r ->
                    messages += ChatMessage.makeTool(r.output.orEmpty(), r.id.orEmpty(), r.isError)
                }
            }
        }
        val defs = tools.map { ToolDef(it.name, it.description, it.requiredParameters.map { p -> p.name }) }
        sink.emit(
            AiEvent(
                AiEventKind.MODEL_CALL,
                "模型调用 ${model.id}",
                detail = "消息 ${messages.size} 条 · 工具 ${defs.size} 个",
                backend = engine.backendId,
                provider = provider.toString(),
                model = model.id,
            ),
        )
        val result = engine.generate(GenerateRequest(system = system, messages = messages, tools = defs))
        if (!result.ok) {
            sink.emit(AiEvent(AiEventKind.ERROR, "模型调用失败", detail = result.error))
            throw LLMClientException(engine.backendId, result.error, null)
        }
        val parts = ArrayList<MessagePart.ResponsePart>()
        if (result.text.isNotBlank()) parts += MessagePart.Text(result.text)
        result.toolCalls.forEach { call ->
            parts += MessagePart.Tool.Call(call.id, call.name, call.argsJson)
        }
        return Message.Assistant(parts, ResponseMetaInfo(timestamp = Clock.System.now()))
    }

    override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult =
        error("${engine.backendId} moderation is not supported")

    override fun executeStreaming(prompt: Prompt, model: LLModel): kotlinx.coroutines.flow.Flow<ai.koog.prompt.streaming.StreamFrame> = emptyFlow()

    override fun close() = Unit
}

class GeminiKoogClient(cfg: AIConfig, sink: AiEventSink = AiEventSink {}) : EngineKoogClient(GeminiEngine(cfg), LLMProvider.Google, sink)
class OllamaKoogClient(cfg: AIConfig, sink: AiEventSink = AiEventSink {}) : EngineKoogClient(OllamaEngine(cfg), LLMProvider.Ollama, sink)
