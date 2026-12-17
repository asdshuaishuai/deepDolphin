package canopy.ai

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelCatalogTest {
    @Test
    fun parsesOfficialFlatShapeAndKeepsNullEndpointAbsent() {
        val catalog = ModelCatalog.parse(
            """
            {
              "openai": {
                "name": "OpenAI",
                "api": null,
                "models": {
                  "gpt-test": {
                    "name": "GPT Test",
                    "tool_call": true,
                    "reasoning": false,
                    "context": 128000,
                    "output": 8192,
                    "cost_in": 1.25,
                    "cost_out": 5.0
                  }
                }
              },
              "deepseek": {
                "name": "DeepSeek",
                "api": "https://api.deepseek.com",
                "models": {
                  "deepseek-chat": {"name":"DeepSeek Chat","tool_call":true,"context":0,"output":0}
                }
              }
            }
            """.trimIndent(),
        )
        val openai = assertNotNull(catalog.provider("openai"))
        assertNull(openai.api, "JsonNull 不能变成字符串 null")
        assertEquals(listOf(ApiFormat.OPENAI_CHAT, ApiFormat.OPENAI_RESPONSES), openai.supportedFormats)
        val model = assertNotNull(openai.model("gpt-test"))
        assertTrue(model.toolCall)
        assertFalse(model.reasoning)
        assertEquals(128000L, model.contextTokens)
        assertEquals(1.25, model.costInputPerMTok)
        val deepseek = assertNotNull(catalog.provider("deepseek"))
        assertEquals("https://api.deepseek.com", deepseek.api)
        assertNull(deepseek.model("deepseek-chat")?.contextTokens, "目录里的 0 是未知，不是零上下文")
        assertNull(deepseek.model("deepseek-chat")?.outputTokens)
    }

    @Test
    fun parsesNestedProviderAndArrayModelShapes() {
        val catalog = ModelCatalog.parse(
            """
            {
              "providers": [
                {
                  "id": "mirror",
                  "name": "Mirror",
                  "api": "https://mirror.example/v1",
                  "models": [
                    {
                      "id": "m1",
                      "name": "Model One",
                      "tool_call": true,
                      "limit": {"context": 64000, "output": 4096},
                      "cost": {"input": 0.5, "output": 1.5}
                    }
                  ]
                }
              ]
            }
            """.trimIndent(),
        )
        val provider = assertNotNull(catalog.provider("mirror"))
        assertEquals("https://mirror.example/v1", provider.api)
        val model = assertNotNull(provider.model("m1"))
        assertEquals(64000L, model.contextTokens)
        assertEquals(4096L, model.outputTokens)
        assertEquals(0.5, model.costInputPerMTok)
        assertEquals(1.5, model.costOutputPerMTok)
    }

    @Test
    fun parsesV2ModelProtocolsAndEndpoints() {
        val catalog = ModelCatalog.parse(
            """
            {
              "openai": {
                "id": "openai",
                "name": "OpenAI",
                "npm": "@ai-sdk/openai",
                "models": {
                  "gpt-test": {
                    "id": "gpt-test",
                    "name": "GPT Test",
                    "capabilities": {
                      "tools": {"supported": true},
                      "reasoning": {"supported": true}
                    },
                    "limit": {"context": 128000, "output": 8192},
                    "cost": {"text": {"input": {"price": 1.25}, "output": {"price": 5.0}}},
                    "api": {
                      "chat-completions": {"base_url": "https://api.openai.com/v1"},
                      "responses": {"base_url": "https://api.openai.com/v1"}
                    },
                    "recommended_api": "responses"
                  }
                }
              }
            }
            """.trimIndent(),
        )
        val provider = assertNotNull(catalog.provider("openai"))
        val model = assertNotNull(provider.model("gpt-test"))
        assertTrue(model.toolCall)
        assertTrue(model.reasoning)
        assertEquals(128000L, model.contextTokens)
        assertEquals(1.25, model.costInputPerMTok)
        assertEquals(listOf(ApiFormat.OPENAI_RESPONSES, ApiFormat.OPENAI_CHAT), model.supportedFormats)
        assertEquals(ApiFormat.OPENAI_RESPONSES, model.suggestedFormat)
        assertEquals("https://api.openai.com/v1", provider.endpoint(model, ApiFormat.OPENAI_RESPONSES))
        assertEquals(listOf(ApiFormat.OPENAI_RESPONSES, ApiFormat.OPENAI_CHAT), provider.formatsFor(model))
        val corrected = catalog.selection("openai", "gpt-test", ApiFormat.ANTHROPIC)
        assertEquals(ApiFormat.OPENAI_RESPONSES, corrected.format)
        assertEquals("https://api.openai.com/v1", corrected.endpoint)
        val manual = catalog.selection("openai", "manual-model", ApiFormat.OPENAI_CHAT)
        assertNull(manual.model)
        assertEquals(ApiFormat.OPENAI_CHAT, manual.format)
        assertNull(manual.endpoint, "手填未收录模型不能借别的模型端点")
    }

    @Test
    fun emptyRefreshDoesNotReplaceExistingCache() {
        val home = Files.createTempDirectory("canopy-catalog-test").toFile()
        val cache = File(home, ".cache/canopy/models-dev.json")
        cache.parentFile.mkdirs()
        val original = """{"deepseek":{"name":"DeepSeek","api":"https://api.deepseek.com","models":{"chat":{"name":"Chat"}}}}"""
        cache.writeText(original)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.requestBody.use { it.readBytes() }
            val bytes = "{}".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val result = ModelCatalogStore.refresh(home, "http://127.0.0.1:${server.address.port}/api.json")
            assertTrue(result.isFailure)
            assertEquals(original, cache.readText())
        } finally {
            server.stop(0)
            home.deleteRecursively()
        }
    }

    @Test
    fun bundledSnapshotIsPresentAndHasNoLiteralNullEndpoints() {
        val catalog = assertNotNull(ModelCatalogStore.bundled(), "随包 models.dev 快照不能缺席")
        assertTrue(catalog.providers.size >= 300, "v2 chat 快照应覆盖主要目录，实际 ${catalog.providers.size}")
        assertFalse(catalog.providers.any { it.api == "null" })
        for (id in listOf("openai", "anthropic", "google", "deepseek", "openrouter")) {
            val provider = assertNotNull(catalog.provider(id), "缺少 provider $id")
            assertTrue(provider.models.any { it.endpoints.isNotEmpty() }, "$id 缺少模型级协议/端点")
        }
    }
}
