package canopy.ai

import canopy.agent.FakeMcpServer
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KoogAgentBackendTest {
    private fun fakeMcpCommand(): List<String> {
        val java = File(System.getProperty("java.home"), "bin/java").absolutePath
        return listOf(java, "-cp", System.getProperty("java.class.path"), FakeMcpServer::class.java.name)
    }

    private suspend fun runToolLoop(
        format: ApiFormat,
        model: String,
        firstResponse: String,
        secondResponse: String,
    ) {
        val calls = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val n = calls.incrementAndGet()
            val body = if (n == 1) firstResponse else secondResponse
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val cfg = AIConfig(
                providerID = "custom",
                model = model,
                baseURL = "http://127.0.0.1:${server.address.port}",
                apiKey = "test-key",
                apiFormat = format,
            )
            val events = mutableListOf<String>()
            KoogAgentBackend("unused", cfg, fakeMcpCommand()).use { backend ->
                val result = backend.run(AgentTask(prompt = "run fake context")) { events += it }
                assertTrue(result.ok, result.error ?: "unknown error")
                assertEquals("done", result.text)
                assertEquals(2, calls.get())
                assertTrue(events.any { it.contains("get_group_context") })
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun koogRunsGeminiToolLoopThroughEngineAdapter() = runBlocking {
        runToolLoop(
            ApiFormat.GEMINI,
            "gemini-test",
            """{"candidates":[{"content":{"parts":[{"functionCall":{"name":"get_group_context","args":{}}}]}}]}""",
            """{"candidates":[{"content":{"parts":[{"text":"done"}]}}]}""",
        )
    }

    @Test
    fun koogRunsOllamaToolLoopThroughEngineAdapter() = runBlocking {
        runToolLoop(
            ApiFormat.OLLAMA,
            "qwen-test",
            """{"message":{"role":"assistant","content":"","tool_calls":[{"function":{"name":"get_group_context","arguments":{}}}]}}""",
            """{"message":{"role":"assistant","content":"done"}}""",
        )
    }

    @Test
    fun koogRunsAnthropicToolLoopThroughEngineAdapter() = runBlocking {
        runToolLoop(
            ApiFormat.ANTHROPIC,
            "claude-test",
            """{"content":[{"type":"tool_use","id":"a1","name":"get_group_context","input":{}}]}""",
            """{"content":[{"type":"text","text":"done"}]}""",
        )
    }

    @Test
    fun koogRunsResponsesToolLoopThroughEngineAdapter() = runBlocking {
        runToolLoop(
            ApiFormat.OPENAI_RESPONSES,
            "gpt-test",
            """{"output":[{"type":"function_call","call_id":"r1","name":"get_group_context","arguments":"{}"}]}""",
            """{"output":[{"type":"message","content":[{"type":"output_text","text":"done"}]}]}""",
        )
    }

    @Test
    fun koogRejectsUnsafeEndpointBeforeStartingMcp() = runBlocking {
        val cfg = AIConfig(
            providerID = "custom",
            model = "m",
            baseURL = "http://evil.example.com",
            apiKey = "secret",
            apiFormat = ApiFormat.OPENAI_CHAT,
        )
        KoogAgentBackend("unused", cfg, listOf("definitely-not-a-real-mcp")).use { backend ->
            val result = backend.run(AgentTask(prompt = "should not run"))
            assertFalse(result.ok)
            assertTrue(result.error.orEmpty().contains("Base URL"), result.error.orEmpty())
        }
    }

    @Test
    fun koogRunsEngineToolLoopThroughMcp() = runBlocking {
        val calls = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val n = calls.incrementAndGet()
            val body = if (n == 1) {
                """{"id":"chatcmpl-1","object":"chat.completion","created":1,"model":"test-model","choices":[{"index":0,"message":{"role":"assistant","content":null,"tool_calls":[{"id":"call-1","type":"function","function":{"name":"get_group_context","arguments":"{}"}}]},"finish_reason":"tool_calls"}]}"""
            } else {
                """{"id":"chatcmpl-2","object":"chat.completion","created":2,"model":"test-model","choices":[{"index":0,"message":{"role":"assistant","content":"done"},"finish_reason":"stop"}]}"""
            }
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val cfg = AIConfig(
                providerID = "openai",
                model = "test-model",
                baseURL = "http://127.0.0.1:${server.address.port}",
                apiKey = "test-key",
            )
            val events = mutableListOf<String>()
            KoogAgentBackend("unused", cfg, fakeMcpCommand()).use { backend ->
                val result = backend.run(AgentTask(prompt = "run fake context")) { events += it }
                assertTrue(result.ok, result.error ?: "unknown error")
                assertEquals("done", result.text)
                assertEquals(2, calls.get())
                assertTrue(events.any { it.contains("get_group_context") })
            }
        } finally {
            server.stop(0)
        }
    }
}
