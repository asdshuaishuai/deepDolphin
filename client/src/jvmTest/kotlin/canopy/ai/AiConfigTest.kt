// AiConfigTest.kt —— 工具 schema、目录端点与显式协议格式的判据。
//
// 二次验证抓到：properties 被发成了数组（应为以参数名为键的对象），模型拿不到参数名；
// 渠道端点曾经写死在客户端，目录升级后仍会指向旧地址。

package canopy.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AiConfigTest {

    @Test
    fun toolSchemaPropertiesIsAnObjectKeyedByName() {
        val schema = ToolDef("get_project_docs", "读文档", listOf("name")).parametersJson()
        val props = schema["properties"] as? kotlinx.serialization.json.JsonObject
        assertTrue(props != null, "properties 必须是对象，实际：${schema["type"]}")
        val name = props!!["name"] as? kotlinx.serialization.json.JsonObject
        assertEquals("string", name?.get("type").let { it.toString().trim('"') })
        assertEquals("""["name"]""", schema["required"].toString())
    }

    @Test
    fun endpointsComeFromCatalogNotProviderAllowlist() {
        assertEquals("", AIConfig(providerID = "deepseek").effectiveBaseURL(), "客户端不再内置渠道端点")
        assertEquals("", AIConfig(providerID = "anthropic").effectiveBaseURL())
        assertEquals("", AIConfig(providerID = "ollama").effectiveBaseURL())
        assertEquals("https://example.test", AIConfig(providerID = "deepseek", baseURL = "  https://example.test ").effectiveBaseURL(), "保存的目录端点原样使用")
        assertEquals("", AIConfig(providerID = "custom").effectiveBaseURL())
    }

    @Test
    fun configuredRequiresCatalogEndpointButLocalFormatsDoNotRequireKey() {
        var why: String? = null
        assertFalse(AIConfig(providerID = "deepseek", apiKey = "k").isConfigured { why = it }, "没有目录端点就不能猜")
        assertTrue(why!!.contains("deepseek"))
        assertTrue(AIConfig(providerID = "deepseek", baseURL = "https://api.deepseek.com", apiKey = "k").isConfigured())
        assertFalse(AIConfig(providerID = "deepseek", baseURL = "https://api.deepseek.com", apiKey = "").isConfigured { why = it })
        assertTrue(why!!.contains("API Key"))
        assertTrue(AIConfig(providerID = "ollama", baseURL = "http://localhost:11434", apiFormat = ApiFormat.OLLAMA).isConfigured(), "本地服务不需要 key")
        assertFalse(AIConfig(providerID = "custom", apiKey = "k").isConfigured { why = it })
        assertTrue(why!!.contains("custom"), "没端点要点名说出来")
        assertTrue(AIConfig(providerID = "mock").isConfigured(), "mock 只走本地状态机")
    }

    @Test
    fun metadataHintsSelectOnlyCompatibleFormats() {
        assertEquals(listOf(ApiFormat.ANTHROPIC), ApiFormat.supported("anthropic", "@ai-sdk/anthropic", "https://api.anthropic.com/v1"))
        assertEquals(listOf(ApiFormat.GEMINI), ApiFormat.supported("google", "@ai-sdk/google", "https://generativelanguage.googleapis.com/v1beta"))
        assertEquals(listOf(ApiFormat.OLLAMA), ApiFormat.supported("ollama", null, "http://localhost:11434"))
        assertEquals(listOf(ApiFormat.OPENAI_CHAT, ApiFormat.OPENAI_RESPONSES), ApiFormat.supported("openai", "@ai-sdk/openai", "https://api.openai.com/v1"))
        assertEquals(listOf(ApiFormat.OPENAI_CHAT), ApiFormat.supported("deepseek", "@ai-sdk/openai-compatible", "https://api.deepseek.com"))
        assertEquals(listOf(ApiFormat.OPENAI_CHAT), ApiFormat.supported("unknown", null, "https://example.test"))
        assertEquals(ApiFormat.ANTHROPIC, ApiFormat.suggest("anthropic", null, null))
    }

    @Test
    fun blankLegacyEndpointMigratesFromCatalog() {
        val catalog = ModelCatalog.parse(
            """{"deepseek":{"name":"DeepSeek","api":"https://api.deepseek.com","models":{"chat":{"name":"Chat","tool_call":true}}}}""",
        )
        val legacy = AiSettings(providerID = "deepseek", model = "chat", baseURL = "")
        val migrated = AiSettingsMigration.resolve(legacy, catalog)
        assertEquals("https://api.deepseek.com", migrated.baseURL)
        assertEquals(ApiFormat.OPENAI_CHAT, migrated.apiFormat)
        assertEquals(legacy, AiSettingsMigration.resolve(legacy, null))
    }

    @Test
    fun factoryUsesExplicitFormat() {
        val cfg = AIConfig(providerID = "custom", baseURL = "https://example.test", apiKey = "k")
        assertEquals("openai-chat", AIEngineFactory.create(cfg).backendId)
        assertEquals("openai-responses", AIEngineFactory.create(cfg.copy(apiFormat = ApiFormat.OPENAI_RESPONSES)).backendId)
        assertEquals("anthropic", AIEngineFactory.create(cfg.copy(apiFormat = ApiFormat.ANTHROPIC)).backendId)
        assertEquals("gemini", AIEngineFactory.create(cfg.copy(apiFormat = ApiFormat.GEMINI)).backendId)
        assertEquals("ollama", AIEngineFactory.create(cfg.copy(apiFormat = ApiFormat.OLLAMA)).backendId)
    }
}
