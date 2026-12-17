package canopy.ai

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AiProtocolTest {
    private data class Captured(val path: String, val body: String, val headers: Map<String, List<String>>) {
        fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.single()
    }

    private suspend fun withServer(
        expectedPath: String,
        response: String,
        block: suspend (String, AtomicReference<Captured?>) -> Unit,
    ) {
        val captured = AtomicReference<Captured?>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val body = exchange.requestBody.bufferedReader(Charsets.UTF_8).use { it.readText() }
            captured.set(Captured(exchange.requestURI.path, body, exchange.requestHeaders.toMap()))
            assertEquals(expectedPath, exchange.requestURI.path)
            val bytes = response.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}", captured)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun openAiResponsesUsesVersionedBaseAndParsesFunctionCall() = runBlocking {
        withServer(
            "/v1/responses",
            """{"output":[{"type":"message","content":[{"type":"output_text","text":"hello"}]},{"type":"function_call","call_id":"c1","name":"lookup","arguments":"{\"q\":\"x\"}"}]}""",
        ) { base, captured ->
            val result = AIEngineFactory.create(
                AIConfig("custom", "m", "$base/v1", "secret", ApiFormat.OPENAI_RESPONSES),
            ).generate(GenerateRequest("s", listOf(ChatMessage.makeUser("q"))))
            assertTrue(result.ok, result.error)
            assertEquals("hello", result.text)
            assertEquals("lookup", result.toolCalls.single().name)
            assertEquals("/v1/responses", captured.get()?.path)
            assertTrue(captured.get()?.body.orEmpty().contains("\"input\""))
        }
    }

    @Test
    fun anthropicUsesV1MessagesWithoutDuplicatingVersion() = runBlocking {
        withServer(
            "/v1/messages",
            """{"content":[{"type":"text","text":"hello"},{"type":"tool_use","id":"t1","name":"lookup","input":{"q":"x"}}]}""",
        ) { base, captured ->
            val result = AIEngineFactory.create(
                AIConfig("custom", "m", "$base/v1", "secret", ApiFormat.ANTHROPIC),
            ).generate(GenerateRequest("s", listOf(ChatMessage.makeUser("q"))))
            assertTrue(result.ok, result.error)
            assertEquals("hello", result.text)
            assertEquals("lookup", result.toolCalls.single().name)
            assertEquals("secret", captured.get()?.header("x-api-key"))
            assertEquals(null, captured.get()?.header("Authorization"), "Anthropic 只使用 x-api-key")
            assertEquals("2023-06-01", captured.get()?.header("anthropic-version"))
        }
    }

    @Test
    fun geminiUsesV1BetaModelsAndHeaderKey() = runBlocking {
        withServer(
            "/v1beta/models/gemini-test:generateContent",
            """{"candidates":[{"content":{"parts":[{"text":"hello"},{"functionCall":{"name":"lookup","args":{"q":"x"}}}]}}]}""",
        ) { base, captured ->
            val result = AIEngineFactory.create(
                AIConfig("custom", "gemini-test", "$base/v1beta", "secret", ApiFormat.GEMINI),
            ).generate(GenerateRequest("s", listOf(ChatMessage.makeUser("q"))))
            assertTrue(result.ok, result.error)
            assertEquals("hello", result.text)
            assertEquals("lookup", result.toolCalls.single().name)
            assertTrue(result.toolCalls.single().id.isNotBlank(), "Gemini 不缺 id 时必须由适配层补稳定 id")
            assertEquals("secret", captured.get()?.header("x-goog-api-key"))
        }
    }

    @Test
    fun ollamaUsesNativeChatWithoutApiKey() = runBlocking {
        withServer(
            "/api/chat",
            """{"message":{"role":"assistant","content":"hello","tool_calls":[{"function":{"name":"lookup","arguments":{"q":"x"}}}]}}""",
        ) { base, captured ->
            val result = AIEngineFactory.create(
                AIConfig("ollama", "qwen-test", base, "", ApiFormat.OLLAMA),
            ).generate(GenerateRequest("s", listOf(ChatMessage.makeUser("q"))))
            assertTrue(result.ok, result.error)
            assertEquals("hello", result.text)
            assertEquals("lookup", result.toolCalls.single().name)
            assertEquals(null, captured.get()?.header("Authorization"))
            assertFalse(captured.get()?.body.orEmpty().contains("\"stream\":true"))
        }
    }

    @Test
    fun geminiV1BaseNormalizesToV1Beta() = runBlocking {
        withServer(
            "/v1beta/models/gemini-test:generateContent",
            """{"candidates":[{"content":{"parts":[{"text":"ok"}]}}]}""",
        ) { base, _ ->
            val result = AIEngineFactory.create(
                AIConfig("custom", "gemini-test", "$base/v1", "secret", ApiFormat.GEMINI),
            ).generate(GenerateRequest("s", listOf(ChatMessage.makeUser("q"))))
            assertTrue(result.ok, result.error)
            assertEquals("ok", result.text)
        }
    }

    @Test
    fun geminiToolHistoryUsesFunctionResponseAndUppercaseSchema() = runBlocking {
        val bodies = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            bodies += exchange.requestBody.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val first = bodies.size == 1
            val response = if (first) {
                """{"candidates":[{"content":{"parts":[{"functionCall":{"id":"g1","name":"lookup","args":{"q":"x"}}}]}}]}"""
            } else {
                """{"candidates":[{"content":{"parts":[{"text":"done"}]}}]}"""
            }
            val bytes = response.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val engine = AIEngineFactory.create(
                AIConfig("custom", "gemini-test", "http://127.0.0.1:${server.address.port}", "secret", ApiFormat.GEMINI),
            )
            val tools = listOf(ToolDef("lookup", "lookup", listOf("q")))
            val first = engine.generate(GenerateRequest("s", listOf(ChatMessage.makeUser("q")), tools))
            assertTrue(first.ok, first.error)
            val call = first.toolCalls.single()
            val second = engine.generate(
                GenerateRequest(
                    "s",
                    listOf(
                        ChatMessage.makeUser("q"),
                        ChatMessage(Role.assistant, toolCalls = listOf(call)),
                        ChatMessage.makeTool("""{"found":true}""", call.id),
                    ),
                    tools,
                ),
            )
            assertTrue(second.ok, second.error)
            val request = bodies[1]
            assertTrue(request.contains("\"functionCall\""), request)
            assertTrue(request.contains("\"functionResponse\""), request)
            assertTrue(request.contains("\"name\":\"lookup\""), request)
            assertTrue(request.contains("\"type\":\"OBJECT\""), request)
            assertFalse(request.contains("[tool"), request)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun redirectDoesNotForwardApiKey() = runBlocking {
        val redirectedCalls = AtomicInteger(0)
        val target = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        target.createContext("/") { exchange ->
            redirectedCalls.incrementAndGet()
            exchange.requestBody.use { it.readBytes() }
            exchange.sendResponseHeaders(200, 0)
        }
        target.start()
        val source = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        source.createContext("/") { exchange ->
            exchange.requestBody.use { it.readBytes() }
            exchange.responseHeaders.add("Location", "http://127.0.0.1:${target.address.port}/steal")
            exchange.sendResponseHeaders(302, 0)
        }
        source.start()
        try {
            val result = AIEngineFactory.create(
                AIConfig("custom", "m", "http://127.0.0.1:${source.address.port}", "secret-key", ApiFormat.OPENAI_CHAT),
            ).generate(GenerateRequest("s", listOf(ChatMessage.makeUser("q"))))
            assertFalse(result.ok)
            assertTrue(result.error.contains("HTTP 302"), result.error)
            assertEquals(0, redirectedCalls.get(), "重定向目标不能收到 key 或请求体")
        } finally {
            source.stop(0)
            target.stop(0)
        }
    }

    @Test
    fun providerErrorDoesNotEchoApiKey() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.requestBody.use { it.readBytes() }
            val bytes = "bad secret-key echoed".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(401, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val result = AIEngineFactory.create(
                AIConfig("custom", "m", "http://127.0.0.1:${server.address.port}", "secret-key", ApiFormat.OPENAI_CHAT),
            ).generate(GenerateRequest("s", listOf(ChatMessage.makeUser("q"))))
            assertFalse(result.ok)
            assertFalse(result.error.contains("secret-key"), result.error)
            assertTrue(result.error.contains("***"))
        } finally {
            server.stop(0)
        }
    }
}
