package canopy.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AiOperationLogTest {
    @Test
    fun operationKeepsKindScopeAndBackendMetadata() {
        val store = AiOperationStore()
        val id = store.begin(AiOperationKind.DEEP_UPDATE, "repo", "深度更新")
        store.record(id, AiEvent(AiEventKind.MODEL_CALL, "调用", backend = "koog", provider = "openai", model = "m"))
        store.finish(id, AiOperationStatus.SUCCEEDED, "完成", "answer")
        val entries = store.entries.value
        assertEquals(3, entries.size)
        assertTrue(entries.all { it.kind == AiOperationKind.DEEP_UPDATE && it.scope == "repo" })
        assertEquals("koog", entries.last().backend)
        assertEquals("openai", entries.last().provider)
        assertEquals("m", entries.last().model)
        assertEquals(AiOperationStatus.SUCCEEDED, entries.last().status)
        assertEquals("answer", entries.last().detail)
    }

    @Test
    fun secretsAreRedactedFromEveryTextField() {
        val store = AiOperationStore()
        val id = store.begin(AiOperationKind.AGENT, "repo", "task")
        store.record(
            id,
            AiEvent(
                AiEventKind.PROGRESS,
                "api_key=sk-secret Authorization: Bearer abc.def",
                detail = "https://user:pass@example.com/path token=xyz {\"apiKey\":\"json-secret\"}",
            ),
        )
        val text = store.entries.value.last().let { "${it.message}\n${it.detail}" }
        assertFalse(text.contains("sk-secret"))
        assertFalse(text.contains("abc.def"))
        assertFalse(text.contains("user:pass"))
        assertFalse(text.contains("token=xyz"))
        assertFalse(text.contains("json-secret"))
        assertTrue(text.contains("[REDACTED]"))
    }

    @Test
    fun logIsBoundedAndCanBeCleared() {
        val store = AiOperationStore(maxEntries = 3)
        val id = store.begin(AiOperationKind.AGENT, "repo", "task")
        repeat(10) { store.record(id, AiEvent(AiEventKind.PROGRESS, "event $it")) }
        assertEquals(3, store.entries.value.size)
        assertEquals("event 9", store.entries.value.last().message)
        store.clear()
        assertTrue(store.entries.value.isEmpty())
    }

    @Test
    fun externalNdjsonMapsToolAndErrorEvents() {
        assertEquals(AiEventKind.TOOL_STARTED, externalEvent("""{"type":"tool_use","name":"index_query"}""").kind)
        assertEquals(AiEventKind.TOOL_FINISHED, externalEvent("""{"type":"tool_result","name":"index_query"}""").kind)
        assertEquals(AiEventKind.ERROR, externalEvent("""{"type":"error","message":"bad"}""").kind)
        assertEquals(AiEventKind.PROGRESS, externalEvent("plain text").kind)
    }
}
