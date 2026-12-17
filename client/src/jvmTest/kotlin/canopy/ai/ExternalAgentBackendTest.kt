package canopy.ai

import canopy.agent.AgentCapability
import canopy.agent.SystemAgent
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExternalAgentBackendTest {
    @Test
    fun extractsFinalTextAndIgnoresToolNoise() {
        assertEquals("done", extractText("""{"type":"result","result":"done"}"""))
        assertEquals("hello", extractText("""{"type":"message","content":[{"type":"text","text":"hello"}]}"""))
        assertEquals("", extractText("""{"type":"tool_use","name":"index_query"}"""))
        assertEquals("", extractText("not-json"))
    }

    @Test
    fun refusesUnknownAgentWithoutReadOnlyGuarantee() = runBlocking {
        val agent = SystemAgent(
            id = "unknown",
            displayName = "Unknown",
            executable = File("/tmp/unknown"),
            version = "1",
            capabilities = setOf(AgentCapability.HEADLESS),
        )
        val result = ExternalAgentBackend(agent, allowWrites = false).run(AgentTask("q"))
        assertFalse(result.ok)
        assertTrue(result.error!!.contains("plan/read-only"))
    }
}
