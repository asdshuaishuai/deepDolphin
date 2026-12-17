package canopy.ui

import canopy.engine.DocChange
import canopy.engine.UpdateReceipt
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DeepUpdatePromptTest {
    @Test
    fun promptIncludesEveryPlannedFileIncludingMissingAgentDocs() {
        val plan = UpdateReceipt(
            docs = listOf(
                DocChange("README.md", created = true, preview = "README_DRAFT"),
                DocChange("AGENTS.md", created = true),
                DocChange("AGENT.md", created = true),
                DocChange("CLAUDE.md", created = true),
            ),
        )
        val prompt = deepUpdateAgentPrompt(plan)
        for (file in listOf("README.md", "AGENTS.md", "AGENT.md", "CLAUDE.md")) {
            assertTrue(prompt.contains(file), "计划文件必须进入 prompt：$file")
        }
        assertTrue(prompt.contains("created=true"))
        assertTrue(prompt.contains("README_DRAFT"))
        assertTrue(prompt.contains("缺失文件也会由引擎直接创建"))
    }

    @Test
    fun readmeAndAgentRegionsComeFromOnePolicy() {
        assertEquals(listOf("overview", "progress", "history"), deepUpdateRegions(DocChange("README.md")))
        assertEquals(
            listOf("overview", "architecture", "commands", "progress"),
            deepUpdateRegions(DocChange("docs/AGENTS.md")),
        )
    }

    @Test
    fun dryRunPreviewSurvivesContractEncoding() {
        val plan = UpdateReceipt(docs = listOf(DocChange("README.md", created = true, preview = "draft")))
        val encoded = Json.encodeToString(UpdateReceipt.serializer(), plan)
        assertTrue(encoded.contains("\"preview\":\"draft\""))
    }
}
