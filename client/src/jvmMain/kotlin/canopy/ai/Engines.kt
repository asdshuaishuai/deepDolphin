// Engines.kt —— AI 多协议通道（OpenAI Chat / Responses / Anthropic / Gemini / Ollama）。
//
// 【URL 安全】只放行 https 与精确回环 host；错误体脱敏，避免恶意端点回显 key。
package canopy.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

fun urlAllowed(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase()
    val rawHost = uri.host?.lowercase() ?: return false
    val host = if (rawHost.startsWith("[") && rawHost.endsWith("]")) rawHost.substring(1, rawHost.length - 1) else rawHost
    return scheme == "https" || (scheme == "http" && host in setOf("127.0.0.1", "localhost", "::1"))
}

private fun redact(text: String, key: String): String =
    if (key.isBlank()) text else text.replace(key, "***")

/** 目录里的 api 可能带协议版本段；拼路径时不能把 /v1 或 /v1beta 重复追加。 */
private fun endpoint(base: String, suffix: String): String {
    val root = base.trim().trimEnd('/')
    return if (root.endsWith(suffix)) root else root + suffix
}

private fun anthropicEndpoint(base: String): String {
    val root = base.trim().trimEnd('/')
    return if (root.endsWith("/v1")) "$root/messages" else endpoint(root, "/v1/messages")
}

private fun geminiEndpoint(base: String, model: String): String {
    val root = base.trim().trimEnd('/')
    return when {
        root.endsWith("/models") -> "$root/$model:generateContent"
        root.contains("/v1beta") -> "$root/models/$model:generateContent"
        root.endsWith("/v1") -> "${root.removeSuffix("/v1")}/v1beta/models/$model:generateContent"
        else -> "$root/v1beta/models/$model:generateContent"
    }
}

/** Gemini 的 function declaration 使用大写 JSON Schema 类型；其他字段原样保留。 */
private fun geminiSchema(value: JsonElement): JsonElement {
    if (value !is JsonObject) return value
    return buildJsonObject {
        value.forEach { (key, child) ->
            when (key) {
                "type" -> put(key, child.jsonPrimitive.content.uppercase())
                "properties" -> putJsonObject(key) {
                    child.jsonObject.forEach { (name, property) -> put(name, geminiSchema(property)) }
                }
                "items" -> put(key, geminiSchema(child))
                else -> put(key, child)
            }
        }
    }
}

private fun geminiToolResponse(text: String): JsonObject {
    val parsed = runCatching { Json.parseToJsonElement(text) }.getOrNull()
    return when (parsed) {
        is JsonObject -> parsed
        null -> buildJsonObject { put("result", text) }
        else -> buildJsonObject { put("result", parsed) }
    }
}

interface AIEngine {
    val backendId: String
    fun isConfigured(whyNot: (String) -> Unit = {}): Boolean
    suspend fun generate(req: GenerateRequest): GenerateResult
}

private fun httpPostJson(
    urlStr: String,
    apiKey: String,
    body: String,
    timeoutMs: Int,
    headers: Map<String, String> = emptyMap(),
    sendAuthorization: Boolean = true,
): Pair<Int, String> {
    val url = URI.create(urlStr).toURL()
    val conn = url.openConnection() as HttpURLConnection
    try {
        conn.requestMethod = "POST"
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 10_000
        conn.readTimeout = timeoutMs
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        if (sendAuthorization && apiKey.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer $apiKey")
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val rc = conn.responseCode
        val text = (if (rc in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.readText() ?: ""
        return Pair(rc, text)
    } finally {
        conn.disconnect()
    }
}

private fun messagesJson(messages: List<ChatMessage>): JsonArray = buildJsonArray {
    messages.forEach { m ->
        add(buildJsonObject {
            put("role", m.roleString())
            put("content", m.text)
        })
    }
}

/** 单轮 OpenAI 兼容 /chat/completions（tools = functions 形状）。 */
class OpenAiCompatEngine(private val cfg: AIConfig) : AIEngine {
    override val backendId = "openai-chat"
    override fun isConfigured(whyNot: (String) -> Unit): Boolean = cfg.isConfigured(whyNot)

    override suspend fun generate(req: GenerateRequest): GenerateResult {
        if (!urlAllowed(cfg.effectiveBaseURL())) {
            return GenerateResult(error = "Base URL 不被允许（只放行 https 与精确回环）：${cfg.effectiveBaseURL()}")
        }
        val messages = buildJsonArray {
            add(buildJsonObject { put("role", "system"); put("content", req.system) })
            req.messages.forEach { m ->
                when (m.role) {
                    Role.tool -> add(buildJsonObject {
                        put("role", "tool"); put("content", m.text); put("tool_call_id", m.toolCallId)
                    })
                    Role.assistant -> add(buildJsonObject {
                        put("role", "assistant")
                        if (m.text.isNotBlank()) put("content", m.text)
                        if (m.toolCalls.isNotEmpty()) putJsonArray("tool_calls") {
                            m.toolCalls.forEach { tc ->
                                add(buildJsonObject {
                                    put("id", tc.id); put("type", "function")
                                    put("function", buildJsonObject {
                                        put("name", tc.name); put("arguments", tc.argsJson)
                                    })
                                })
                            }
                        }
                    })
                    else -> add(buildJsonObject { put("role", m.roleString()); put("content", m.text) })
                }
            }
        }
        val body = buildJsonObject {
            put("model", cfg.model.ifBlank { "gpt-4o-mini" })
            put("messages", messages)
            put("max_tokens", req.maxTokens)
            if (req.tools.isNotEmpty()) putJsonArray("tools") {
                req.tools.forEach { td ->
                    add(buildJsonObject {
                        put("type", "function")
                        put("function", buildJsonObject {
                            put("name", td.name); put("description", td.description); put("parameters", td.parametersJson())
                        })
                    })
                }
            }
        }
        return withContext(Dispatchers.IO) {
            try {
                val url = endpoint(cfg.effectiveBaseURL(), "/chat/completions")
                val (rc, text) = httpPostJson(url, cfg.apiKey, body.toString(), req.timeoutMs)
                if (rc !in 200..299) return@withContext GenerateResult(error = "HTTP $rc：${redact(text.take(400), cfg.apiKey)}")
                val obj = Json.parseToJsonElement(text).jsonObject
                obj["error"]?.let { return@withContext GenerateResult(error = "provider 返回错误：${redact(it.toString(), cfg.apiKey)}") }
                val msg = obj["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
                    ?: return@withContext GenerateResult(error = "响应缺 choices.message（provider 契约异常）")
                val calls = msg["tool_calls"]?.jsonArray.orEmpty().mapNotNull { tc ->
                    val f = tc.jsonObject["function"]?.jsonObject ?: return@mapNotNull null
                    ToolCall(
                        id = tc.jsonObject["id"]?.jsonPrimitive?.content ?: "",
                        name = f["name"]?.jsonPrimitive?.content ?: "",
                        argsJson = f["arguments"]?.jsonPrimitive?.content ?: "{}",
                    )
                }
                GenerateResult(text = msg["content"]?.jsonPrimitive?.content ?: "", toolCalls = calls)
            } catch (e: Exception) {
                GenerateResult(error = "请求失败：${e.message}（网络不通 / 超时 / URL 错）")
            }
        }
    }
}

/** OpenAI Responses API：输入用 input，工具用 function 类型，输出读 output。 */
class OpenAiResponsesEngine(private val cfg: AIConfig) : AIEngine {
    override val backendId = "openai-responses"
    override fun isConfigured(whyNot: (String) -> Unit): Boolean = cfg.isConfigured(whyNot)

    override suspend fun generate(req: GenerateRequest): GenerateResult {
        if (!urlAllowed(cfg.effectiveBaseURL())) return GenerateResult(error = "Base URL 不被允许：${cfg.effectiveBaseURL()}")
        val input = buildJsonArray {
            add(buildJsonObject { put("role", "system"); put("content", req.system) })
            req.messages.forEach { m ->
                if (m.role == Role.tool) {
                    add(buildJsonObject { put("type", "function_call_output"); put("call_id", m.toolCallId); put("output", m.text) })
                } else {
                    add(buildJsonObject { put("role", m.roleString()); put("content", m.text) })
                    m.toolCalls.forEach { tc ->
                        add(buildJsonObject {
                            put("type", "function_call"); put("call_id", tc.id); put("name", tc.name); put("arguments", tc.argsJson)
                        })
                    }
                }
            }
        }
        val body = buildJsonObject {
            put("model", cfg.model.ifBlank { "gpt-4o-mini" }); put("input", input); put("max_output_tokens", req.maxTokens)
            if (req.tools.isNotEmpty()) putJsonArray("tools") {
                req.tools.forEach { td ->
                    add(buildJsonObject {
                        put("type", "function"); put("name", td.name); put("description", td.description); put("parameters", td.parametersJson())
                    })
                }
            }
        }
        return withContext(Dispatchers.IO) {
            try {
                val (rc, text) = httpPostJson(endpoint(cfg.effectiveBaseURL(), "/responses"), cfg.apiKey, body.toString(), req.timeoutMs)
                if (rc !in 200..299) return@withContext GenerateResult(error = "HTTP $rc：${redact(text.take(400), cfg.apiKey)}")
                val output = Json.parseToJsonElement(text).jsonObject["output"]?.jsonArray.orEmpty()
                val answer = StringBuilder()
                val calls = mutableListOf<ToolCall>()
                output.forEach { raw ->
                    val o = raw.jsonObject
                    when (o["type"]?.jsonPrimitive?.content) {
                        "message" -> o["content"]?.jsonArray.orEmpty().forEach { c ->
                            if (c.jsonObject["type"]?.jsonPrimitive?.content == "output_text") answer.append(c.jsonObject["text"]?.jsonPrimitive?.content ?: "")
                        }
                        "function_call" -> calls += ToolCall(
                            id = o["call_id"]?.jsonPrimitive?.content ?: "",
                            name = o["name"]?.jsonPrimitive?.content ?: "",
                            argsJson = o["arguments"]?.jsonPrimitive?.content ?: "{}",
                        )
                    }
                }
                GenerateResult(text = answer.toString(), toolCalls = calls)
            } catch (e: Exception) {
                GenerateResult(error = "Responses 请求失败：${e.message}")
            }
        }
    }
}

/** Anthropic /v1/messages（tool_use blocks；header 用 x-api-key）。 */
class AnthropicEngine(private val cfg: AIConfig) : AIEngine {
    override val backendId = "anthropic"
    override fun isConfigured(whyNot: (String) -> Unit): Boolean = cfg.isConfigured(whyNot)

    override suspend fun generate(req: GenerateRequest): GenerateResult {
        if (!urlAllowed(cfg.effectiveBaseURL())) return GenerateResult(error = "Base URL 不被允许：${cfg.effectiveBaseURL()}")
        val msgs = buildJsonArray {
            req.messages.filter { it.role != Role.system }.forEach { m ->
                when (m.role) {
                    Role.tool -> add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("content") {
                            add(buildJsonObject {
                                put("type", "tool_result"); put("tool_use_id", m.toolCallId); put("content", m.text); put("is_error", m.isError)
                            })
                        }
                    })
                    Role.assistant -> add(buildJsonObject {
                        put("role", "assistant")
                        putJsonArray("content") {
                            if (m.text.isNotBlank()) add(buildJsonObject { put("type", "text"); put("text", m.text) })
                            m.toolCalls.forEach { tc ->
                                add(buildJsonObject {
                                    put("type", "tool_use"); put("id", tc.id); put("name", tc.name)
                                    put("input", Json.parseToJsonElement(tc.argsJson.ifBlank { "{}" }))
                                })
                            }
                        }
                    })
                    else -> add(buildJsonObject { put("role", m.roleString()); put("content", m.text) })
                }
            }
        }
        val body = buildJsonObject {
            put("model", cfg.model.ifBlank { "claude-sonnet-4-5" }); put("max_tokens", req.maxTokens); put("system", req.system); put("messages", msgs)
            if (req.tools.isNotEmpty()) putJsonArray("tools") {
                req.tools.forEach { td ->
                    add(buildJsonObject { put("name", td.name); put("description", td.description); put("input_schema", td.parametersJson()) })
                }
            }
        }
        return withContext(Dispatchers.IO) {
            try {
                val (rc, text) = httpPostJson(
                    anthropicEndpoint(cfg.effectiveBaseURL()), cfg.apiKey, body.toString(), req.timeoutMs,
                    mapOf("x-api-key" to cfg.apiKey, "anthropic-version" to "2023-06-01"),
                    sendAuthorization = false,
                )
                if (rc !in 200..299) return@withContext GenerateResult(error = "HTTP $rc：${redact(text.take(400), cfg.apiKey)}")
                val blocks = Json.parseToJsonElement(text).jsonObject["content"]?.jsonArray
                    ?: return@withContext GenerateResult(error = "响应缺 content（provider 契约异常）")
                val answer = StringBuilder()
                val calls = mutableListOf<ToolCall>()
                blocks.forEach { b ->
                    val o = b.jsonObject
                    when (o["type"]?.jsonPrimitive?.content) {
                        "text" -> answer.append(o["text"]?.jsonPrimitive?.content ?: "")
                        "tool_use" -> calls += ToolCall(
                            id = o["id"]?.jsonPrimitive?.content ?: "",
                            name = o["name"]?.jsonPrimitive?.content ?: "",
                            argsJson = o["input"]?.toString() ?: "{}",
                        )
                    }
                }
                GenerateResult(text = answer.toString(), toolCalls = calls)
            } catch (e: Exception) {
                GenerateResult(error = "Anthropic 请求失败：${e.message}")
            }
        }
    }
}

/** Gemini generateContent；工具调用/结果按 functionCall / functionResponse 原语往返。 */
class GeminiEngine(private val cfg: AIConfig) : AIEngine {
    override val backendId = "gemini"
    override fun isConfigured(whyNot: (String) -> Unit): Boolean = cfg.isConfigured(whyNot)

    override suspend fun generate(req: GenerateRequest): GenerateResult {
        if (!urlAllowed(cfg.effectiveBaseURL())) return GenerateResult(error = "Base URL 不被允许：${cfg.effectiveBaseURL()}")
        val toolNames = req.messages.flatMap { it.toolCalls }.associate { it.id to it.name }
        val contents = buildJsonArray {
            req.messages.filter { it.role != Role.system }.forEach { m ->
                val role = if (m.role == Role.assistant) "model" else "user"
                val parts = buildJsonArray {
                    if (m.text.isNotBlank() && m.role != Role.tool) add(buildJsonObject { put("text", m.text) })
                    m.toolCalls.forEach { tc ->
                        val args = runCatching { Json.parseToJsonElement(tc.argsJson.ifBlank { "{}" }) }
                            .getOrElse { buildJsonObject { put("raw", tc.argsJson) } }
                        add(buildJsonObject {
                            put("functionCall", buildJsonObject {
                                put("name", tc.name)
                                put("args", args)
                                if (tc.id.isNotBlank()) put("id", tc.id)
                            })
                        })
                    }
                    if (m.role == Role.tool) {
                        val response = geminiToolResponse(m.text)
                        val part = buildJsonObject {
                            put("functionResponse", buildJsonObject {
                                put("name", toolNames[m.toolCallId] ?: m.toolCallId)
                                put("response", response)
                                if (m.toolCallId.isNotBlank()) put("id", m.toolCallId)
                            })
                        }
                        // 工具结果可能带一段说明文本；functionResponse 必须是独立 part。
                        add(part)
                    }
                }
                add(buildJsonObject {
                    put("role", role)
                    put("parts", parts)
                })
            }
        }
        val body = buildJsonObject {
            put("contents", contents)
            put("systemInstruction", buildJsonObject { putJsonArray("parts") { add(buildJsonObject { put("text", req.system) }) } })
            put("maxOutputTokens", req.maxTokens)
            if (req.tools.isNotEmpty()) putJsonArray("tools") {
                add(buildJsonObject {
                    putJsonArray("functionDeclarations") {
                        req.tools.forEach { td ->
                            add(buildJsonObject {
                                put("name", td.name)
                                put("description", td.description)
                                put("parameters", geminiSchema(td.parametersJson()))
                            })
                        }
                    }
                })
            }
        }
        return withContext(Dispatchers.IO) {
            try {
                val model = URLEncoder.encode(cfg.model.ifBlank { "gemini-2.5-flash" }, Charsets.UTF_8)
                val (rc, text) = httpPostJson(
                    geminiEndpoint(cfg.effectiveBaseURL(), model), "", body.toString(), req.timeoutMs, mapOf("x-goog-api-key" to cfg.apiKey),
                )
                if (rc !in 200..299) return@withContext GenerateResult(error = "HTTP $rc：${redact(text.take(400), cfg.apiKey)}")
                val parts = Json.parseToJsonElement(text).jsonObject["candidates"]?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray
                    ?: return@withContext GenerateResult(error = "响应缺 candidates.content.parts（provider 契约异常）")
                val answer = StringBuilder()
                val calls = mutableListOf<ToolCall>()
                parts.forEachIndexed { index, raw ->
                    val o = raw.jsonObject
                    o["text"]?.jsonPrimitive?.content?.let { answer.append(it) }
                    o["functionCall"]?.jsonObject?.let { f ->
                        calls += ToolCall(
                            id = f["id"]?.jsonPrimitive?.content ?: "gemini-call-$index",
                            name = f["name"]?.jsonPrimitive?.content ?: "",
                            argsJson = f["args"]?.toString() ?: "{}",
                        )
                    }
                }
                GenerateResult(text = answer.toString(), toolCalls = calls)
            } catch (e: Exception) {
                GenerateResult(error = "Gemini 请求失败：${e.message}")
            }
        }
    }
}

/** Ollama 原生 /api/chat；本地服务不要求 key，工具调用形状由引擎适配层继续消费。 */
class OllamaEngine(private val cfg: AIConfig) : AIEngine {
    override val backendId = "ollama"
    override fun isConfigured(whyNot: (String) -> Unit): Boolean = cfg.isConfigured(whyNot)

    override suspend fun generate(req: GenerateRequest): GenerateResult {
        if (!urlAllowed(cfg.effectiveBaseURL())) return GenerateResult(error = "Base URL 不被允许：${cfg.effectiveBaseURL()}")
        val messages = buildJsonArray {
            add(buildJsonObject { put("role", "system"); put("content", req.system) })
            req.messages.forEach { m ->
                add(buildJsonObject {
                    put("role", m.roleString())
                    put("content", m.text)
                    if (m.toolCalls.isNotEmpty()) putJsonArray("tool_calls") {
                        m.toolCalls.forEach { tc ->
                            add(buildJsonObject {
                                put("function", buildJsonObject {
                                    put("name", tc.name)
                                    put("arguments", Json.parseToJsonElement(tc.argsJson.ifBlank { "{}" }))
                                })
                            })
                        }
                    }
                })
            }
        }
        val body = buildJsonObject {
            put("model", cfg.model.ifBlank { "qwen3" }); put("messages", messages); put("stream", false)
            if (req.tools.isNotEmpty()) putJsonArray("tools") {
                req.tools.forEach { td ->
                    add(buildJsonObject {
                        put("type", "function")
                        put("function", buildJsonObject {
                            put("name", td.name); put("description", td.description); put("parameters", td.parametersJson())
                        })
                    })
                }
            }
        }
        return withContext(Dispatchers.IO) {
            try {
                val root = cfg.effectiveBaseURL().trimEnd('/')
                val url = when {
                    root.endsWith("/api/chat") -> root
                    root.endsWith("/api") -> "$root/chat"
                    else -> endpoint(root, "/api/chat")
                }
                val (rc, text) = httpPostJson(url, "", body.toString(), req.timeoutMs)
                if (rc !in 200..299) return@withContext GenerateResult(error = "HTTP $rc：${text.take(400)}")
                val message = Json.parseToJsonElement(text).jsonObject["message"]?.jsonObject
                    ?: return@withContext GenerateResult(error = "响应缺 message（Ollama 契约异常）")
                val calls = message["tool_calls"]?.jsonArray.orEmpty().mapIndexedNotNull { index, raw ->
                    val f = raw.jsonObject["function"]?.jsonObject ?: return@mapIndexedNotNull null
                    val args = f["arguments"]
                    ToolCall(
                        id = "ollama-call-$index",
                        name = f["name"]?.jsonPrimitive?.content ?: "",
                        argsJson = when (args) {
                            is JsonPrimitive -> args.content
                            null -> "{}"
                            else -> args.toString()
                        },
                    )
                }
                GenerateResult(text = message["content"]?.jsonPrimitive?.content ?: "", toolCalls = calls)
            } catch (e: Exception) {
                GenerateResult(error = "Ollama 请求失败：${e.message}")
            }
        }
    }
}

/** 工厂：显式 ApiFormat > mock。 */
object AIEngineFactory {
    fun create(cfg: AIConfig): AIEngine = if (cfg.providerID == "mock") MockEngine() else when (cfg.apiFormat) {
        ApiFormat.OPENAI_CHAT -> OpenAiCompatEngine(cfg)
        ApiFormat.OPENAI_RESPONSES -> OpenAiResponsesEngine(cfg)
        ApiFormat.ANTHROPIC -> AnthropicEngine(cfg)
        ApiFormat.GEMINI -> GeminiEngine(cfg)
        ApiFormat.OLLAMA -> OllamaEngine(cfg)
    }
}

/** mock 通道：脚本状态机（headless 自测全链路，不打真 HTTP）。 */
class MockEngine : AIEngine {
    override val backendId = "mock"
    private var round = 0
    override fun isConfigured(whyNot: (String) -> Unit): Boolean = true
    override suspend fun generate(req: GenerateRequest): GenerateResult {
        round += 1
        return if (req.tools.isNotEmpty() && round == 1) {
            GenerateResult(toolCalls = listOf(ToolCall(id = "mock-1", name = req.tools.first().name, argsJson = "{}")))
        } else {
            GenerateResult(text = "（mock）工具已执行，这是最终回答。")
        }
    }
}
