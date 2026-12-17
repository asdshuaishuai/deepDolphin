package canopy.ai

import canopy.agent.FakeMcpServer
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KoogAgentBackendTest {
    private fun fakeMcpCommand(): List<String> {
        val java = File(System.getProperty("java.home"), "bin/java").absolutePath
        return listOf(java, "-cp", System.getProperty("java.class.path"), FakeMcpServer::class.java.name)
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
