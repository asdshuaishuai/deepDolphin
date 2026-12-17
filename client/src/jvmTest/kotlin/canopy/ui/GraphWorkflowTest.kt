package canopy.ui

import canopy.graphKind

import canopy.engine.Engine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GraphWorkflowTest {
    @Test
    fun legacyConfidenceRoutesConvergeToCodeGraph() {
        assertEquals(GraphKind.INDEX, AppModel.Route.CONFIDENCE.graphKind())
        assertEquals(GraphKind.INDEX, AppModel.Route.PATCHCHECK.graphKind())
        assertEquals(GraphKind.INDEX, AppModel.Route.GRAPH.graphKind())
        assertEquals(GraphKind.ARCH, AppModel.Route.ARCH.graphKind())
        assertEquals(null, AppModel.Route.MILESTONES.graphKind())
    }

    @Test
    fun agentPromptKeepsBasicEnhancedAndArchitectureSeparate() {
        val basic = graphAgentPrompt("index playbook", "repo", GraphKind.INDEX, false)
        assertTrue(basic.contains("基础代码图谱"))
        assertFalse(basic.contains("置信度评估"))

        val enhanced = graphAgentPrompt("dendro playbook", "repo", GraphKind.INDEX, true)
        assertTrue(enhanced.contains("置信度评估"))
        assertTrue(enhanced.contains("OCR"))

        val architecture = graphAgentPrompt("arch playbook", "repo", GraphKind.ARCH, false)
        assertTrue(architecture.contains("独立架构图"))
        assertFalse(architecture.contains("置信度评估"))
    }

    @Test
    fun renderCheckRequiresExplicitExistsTrue() {
        val engine = Engine("")
        assertTrue(engine.parseRenderCheckExists("""{"exists":true,"path":"/tmp/index.html"}"""))
        assertFalse(engine.parseRenderCheckExists("""{"exists":false,"path":""}"""))
        assertFalse(engine.parseRenderCheckExists("""{"path":"/tmp/index.html"}"""))
        assertFalse(engine.parseRenderCheckExists("not-json"))
    }
}
