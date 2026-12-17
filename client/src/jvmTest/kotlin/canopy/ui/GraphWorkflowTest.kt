package canopy.ui

import canopy.graphKind

import canopy.engine.Engine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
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
    fun lateProbeCannotClearNewRender() = runBlocking {
        val model = AppModel("stub-nonexistent")
        try {
            val probeStarted = CompletableDeferred<Unit>()
            val releaseProbe = CompletableDeferred<Unit>()
            val vm = GraphPageModel(
                projectName = "repo",
                kind = GraphKind.INDEX,
                model = model,
                renderOperation = { _, _, _ -> "/tmp/index.html · reused" },
                probeOperation = {
                    probeStarted.complete(Unit)
                    releaseProbe.await()
                    false to ""
                },
            )
            val probe = launch { vm.probeExisting() }
            probeStarted.await()
            val render = launch { vm.render(background = false) }
            yield()
            assertFalse(render.isCompleted, "probe 未完成时 render 必须排队，不能与引擎探测并发")
            releaseProbe.complete(Unit)
            probe.join()
            render.join()
            assertEquals("/tmp/index.html", vm.htmlPath, "后到的负探测不能清掉新渲染产物")
        } finally {
            model.stop()
        }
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
