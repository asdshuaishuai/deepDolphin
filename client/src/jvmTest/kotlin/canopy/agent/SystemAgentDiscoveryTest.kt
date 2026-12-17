package canopy.agent

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SystemAgentDiscoveryTest {
    @Test
    fun helpTextMapsToRealCapabilities() {
        val caps = capabilitiesFromHelp(
            "claude-code",
            "--output-format stream-json --permission-mode plan --resume --mcp",
        )
        assertTrue(AgentCapability.HEADLESS in caps)
        assertTrue(AgentCapability.JSON in caps)
        assertTrue(AgentCapability.NDJSON in caps)
        assertTrue(AgentCapability.PLAN in caps)
        assertTrue(AgentCapability.RESUME in caps)
        assertTrue(AgentCapability.MCP in caps)
    }

    @Test
    fun configurationPresenceIsNotExecutablePresence() {
        val home = Files.createTempDirectory("canopy-agent-home").toFile()
        try {
            File(home, ".codex").mkdirs()
            val discovery = discoverSystemAgents(env = emptyMap(), home = home)
            assertEquals(listOf("codex"), discovery.configuredButMissing)
            assertTrue(discovery.agents.isEmpty())
        } finally {
            home.deleteRecursively()
        }
    }

    @Test
    fun candidatePathsIncludeUserBinAfterPath() {
        val home = File("/tmp/home")
        val paths = candidatePaths(mapOf("PATH" to "/a:/b"), home)
        assertEquals(listOf(File("/a"), File("/b"), File(home, ".local/bin")), paths)
    }
}
