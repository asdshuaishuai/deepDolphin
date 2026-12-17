package canopy.agent

import canopy.engine.EngineLocator

import kotlinx.coroutines.runBlocking
import java.io.File
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class McpClientTest {
    private fun command(): List<String> {
        val java = File(System.getProperty("java.home"), "bin/java").absolutePath
        val cp = System.getProperty("java.class.path")
        return listOf(java, "-cp", cp, "canopy.agent.FakeMcpServer")
    }

    @Test
    fun initializesListsToolsAndCallsWithoutBusinessDispatch() = runBlocking {
        McpClient(command()).use { mcp ->
            val init = mcp.initialize()
            assertEquals("2024-11-05", init["result"]?.jsonObject?.get("protocolVersion")?.jsonPrimitive?.content)
            val tools = mcp.listTools()
            assertEquals(listOf("get_group_context"), tools.map { it.name })
            val result = mcp.callTool("get_group_context", buildJsonObject { })
            assertFalse(result.isError)
            assertEquals("fake context", result.text)
        }
    }

    @Test
    fun closesCleanlyWhenServerExitsEarly() = runBlocking {
        val java = File(System.getProperty("java.home"), "bin/java").absolutePath
        val cmd = listOf(java, "-version")
        val error = runCatching { McpClient(cmd).use { it.initialize() } }.exceptionOrNull()
        assertTrue(error is McpException)
    }

    @Test
    fun realEngineMcpExposesCanonicalTools() = runBlocking {
        val probe = EngineLocator.probe()
        if (!probe.found) {
            println("SKIP 真实引擎 MCP 冒烟：本机未找到 cambium")
        } else {
            McpClient(listOf(probe.path, "mcp")).use { mcp ->
                mcp.initialize()
                val tools = mcp.listTools()
                assertTrue(tools.any { it.name == "index_query" })
                assertTrue(tools.any { it.name == "arch_gen" })
                assertTrue(tools.any { it.name == "dendro_gen" })
                val result = mcp.callTool("list_projects", buildJsonObject { })
                assertFalse(result.isError, result.text)
            }
        }
    }
}
