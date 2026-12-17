// AiModels.kt —— AI 通道的协议形状与 models.dev 目录消费的配置模型。
//
// 【零依赖纪律】不放网络/UI/引擎依赖：AgentConversation / 判定层直接消费 ChatMessage。
package canopy.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.add

enum class Role { system, user, assistant, tool }

/** 一次原生工具调用（OpenAI 形状；Anthropic 侧由通道转换 tool_use blocks）。 */
data class ToolCall(val id: String, val name: String, val argsJson: String)

/** 一条对话消息。isError 只给界面用（「工具根本没跑」靠标记，不靠文案匹配）。 */
data class ChatMessage(
    val role: Role,
    val text: String = "",
    val toolCalls: List<ToolCall> = emptyList(),
    val toolCallId: String = "",
    val isError: Boolean = false,
) {
    companion object {
        fun makeUser(t: String) = ChatMessage(Role.user, text = t)
        fun makeAssistant(t: String) = ChatMessage(Role.assistant, text = t)
        fun makeTool(t: String, callId: String, isError: Boolean = false) =
            ChatMessage(Role.tool, text = t, toolCallId = callId, isError = isError)
        fun makeSystem(t: String) = ChatMessage(Role.system, text = t)
    }

    fun roleString(): String = when (role) {
        Role.system -> "system"; Role.user -> "user"; Role.assistant -> "assistant"; Role.tool -> "tool"
    }
}

/** 工具定义（发给模型契约的唯一来源；params → JSON Schema 在通道内组装）。 */
data class ToolDef(val name: String, val description: String, val requiredParams: List<String>) {
    /** OpenAI functions 形状的 parameters JSON Schema（与 deepin AIEngine::parametersJSON 同构）。 */
    fun parametersJson(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            requiredParams.forEach { p ->
                putJsonObject(p) {
                    put("type", "string")
                    put("description", p)
                }
            }
        }
        putJsonArray("required") { requiredParams.forEach { add(it) } }
    }
}

data class GenerateRequest(
    val system: String,
    val messages: List<ChatMessage>,
    val tools: List<ToolDef> = emptyList(),
    val maxTokens: Int = 4000,
    val timeoutMs: Int = 120_000,
)

data class GenerateResult(
    val text: String = "",
    val toolCalls: List<ToolCall> = emptyList(),
    val error: String = "", // ok=false 时的中文原因（可指导下一步）
) {
    val ok: Boolean get() = error.isEmpty()
}

/** 端点兼容格式；custom endpoint 只是来源，不是第六种协议。 */
enum class ApiFormat(val id: String) {
    OPENAI_CHAT("openai-chat"),
    OPENAI_RESPONSES("openai-responses"),
    ANTHROPIC("anthropic"),
    GEMINI("gemini"),
    OLLAMA("ollama"),
    ;

    companion object {
        fun fromId(id: String?): ApiFormat? = entries.firstOrNull { it.id == id }

        /** models.dev 的 api 是端点、不是协议声明；npm/端点特征只用于给建议，最终选择显式持久化。 */
        fun suggest(providerId: String, npm: String?, api: String?): ApiFormat =
            supported(providerId, npm, api).first()

        /**
         * 目录没有独立的 protocol 字段，这里只把 npm / 端点 / provider id 给出的线索翻译成可选格式。
         * 未知渠道按 OpenAI 兼容处理；自定义端点始终在设置页提供全部格式，不在这里收紧。
         */
        fun supported(providerId: String, npm: String?, api: String?): List<ApiFormat> {
            val hint = (npm.orEmpty() + " " + api.orEmpty()).lowercase()
            return when {
                "anthropic" in hint -> listOf(ANTHROPIC)
                "generativelanguage" in hint || "google" in hint || "gemini" in hint -> listOf(GEMINI)
                "ollama" in hint -> listOf(OLLAMA)
                "responses" in hint -> listOf(OPENAI_RESPONSES, OPENAI_CHAT)
                "openai-compatible" in hint -> listOf(OPENAI_CHAT)
                "openai" in hint -> listOf(OPENAI_CHAT, OPENAI_RESPONSES)
                else -> when (providerId.lowercase()) {
                    "anthropic" -> listOf(ANTHROPIC)
                    "google", "google-vertex", "gemini" -> listOf(GEMINI)
                    "ollama" -> listOf(OLLAMA)
                    "openai" -> listOf(OPENAI_CHAT, OPENAI_RESPONSES)
                    else -> listOf(OPENAI_CHAT)
                }
            }
        }
    }
}

/** AI 渠道配置（ai.* 键对位；key 只进安全存储，明文回退仅 headless/mock）。 */
data class AIConfig(
    val providerID: String = "deepseek",
    val model: String = "",
    val baseURL: String = "",
    val apiKey: String = "",
    val apiFormat: ApiFormat = ApiFormat.OPENAI_CHAT,
    val customEndpoint: Boolean = false,
) {
    fun effectiveBaseURL(): String = baseURL.trim()

    fun isConfigured(whyNot: (String) -> Unit = {}): Boolean = when {
        providerID == "mock" -> true
        effectiveBaseURL().isBlank() -> { whyNot(canopy.ui.L10n.t("cmp.ai.noBaseUrl", providerID)); false }
        apiFormat == ApiFormat.OLLAMA -> true
        apiKey.isBlank() -> { whyNot(canopy.ui.L10n.t("cmp.ai.noKey")); false }
        else -> true
    }
}

// ── settings.conf 的 ai.* 键（C7 持久化；key 不进 conf）──

@Serializable
data class AiSettings(
    @SerialName("ai.providerID") val providerID: String = "deepseek",
    @SerialName("ai.model") val model: String = "",
    @SerialName("ai.baseURL") val baseURL: String = "",
    @SerialName("ai.apiFormat") val apiFormat: ApiFormat = ApiFormat.OPENAI_CHAT,
    @SerialName("ai.customEndpoint") val customEndpoint: Boolean = false,
) {
    fun toConf(): String = "ai.providerID=$providerID\nai.model=$model\nai.baseURL=$baseURL\n" +
        "ai.apiFormat=${apiFormat.id}\nai.customEndpoint=$customEndpoint\n"

    companion object {
        private val KEYS = setOf("ai.providerID", "ai.model", "ai.baseURL", "ai.apiFormat", "ai.customEndpoint")
        /** 与 confWithKey 同纪律：只合并 ai.* 键，其他行原样保留（防「存外观抹定时档」同族事故）。 */
        fun mergeInto(existing: String, cfg: AiSettings): String {
            val cfgMap = mapOf(
                "ai.providerID" to cfg.providerID,
                "ai.model" to cfg.model,
                "ai.baseURL" to cfg.baseURL,
                "ai.apiFormat" to cfg.apiFormat.id,
                "ai.customEndpoint" to cfg.customEndpoint.toString(),
            )
            val out = existing.lines().mapNotNull { line ->
                val key = line.substringBefore('=').trim()
                if (key in KEYS) null else line
            }
            return (out + KEYS.map { "$it=${cfgMap[it]}" }).joinToString("\n") + "\n"
        }

        fun fromConf(text: String): AiSettings {
            val map = text.lines().associate {
                val i = it.indexOf('=')
                if (i > 0) it.substringBefore('=').trim() to it.substringAfter('=', "").trim() else null to ""
            }.filterKeys { it != null }
            val provider = map["ai.providerID"] ?: "deepseek"
            return AiSettings(
                providerID = provider,
                model = map["ai.model"] ?: "",
                baseURL = map["ai.baseURL"] ?: "",
                apiFormat = ApiFormat.fromId(map["ai.apiFormat"]) ?: ApiFormat.suggest(provider, null, map["ai.baseURL"]),
                customEndpoint = map["ai.customEndpoint"]?.toBooleanStrictOrNull() ?: false,
            )
        }
    }
}
