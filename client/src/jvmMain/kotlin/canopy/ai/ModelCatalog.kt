// ModelCatalog.kt —— models.dev 目录解析、随包快照与缓存刷新。
//
// 【为什么不硬编码渠道端点】provider/model/base URL 全部来自目录；v2 的模型级 api 表直接声明
// 协议与 base_url，v1 快照没有该表时才按 npm / endpoint / provider id 给可覆盖的建议。
package canopy.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.zip.GZIPInputStream

data class CatalogModel(
    val id: String,
    val name: String,
    val toolCall: Boolean,
    val reasoning: Boolean,
    val contextTokens: Long?,
    val outputTokens: Long?,
    val costInputPerMTok: Double?,
    val costOutputPerMTok: Double?,
    /** v2: protocol → base_url；v1 快照为空，回退 provider.api。 */
    val endpoints: Map<ApiFormat, String> = emptyMap(),
    val suggestedFormat: ApiFormat? = null,
) {
    val supportedFormats: List<ApiFormat> get() = endpoints.keys.toList()
    fun endpoint(format: ApiFormat): String? = endpoints[format]
}

data class CatalogProvider(
    val id: String,
    val name: String,
    val api: String?,
    val npm: String?,
    val doc: String?,
    val models: List<CatalogModel>,
    val suggestedFormat: ApiFormat,
) {
    val modelWithToolCall: List<CatalogModel> get() = models.filter { it.toolCall }
    val supportedFormats: List<ApiFormat> get() {
        val declared = models.flatMap { it.endpoints.keys }.distinct()
        return declared.ifEmpty { ApiFormat.supported(id, npm, api) }
    }
    fun formatsFor(model: CatalogModel?): List<ApiFormat> =
        model?.supportedFormats?.takeIf { it.isNotEmpty() } ?: supportedFormats
    fun suggestedFor(model: CatalogModel?): ApiFormat = model?.suggestedFormat ?: suggestedFormat
    fun endpoint(model: CatalogModel?, format: ApiFormat): String? =
        model?.endpoint(format) ?: if (model?.endpoints.isNullOrEmpty()) api else null
    fun model(id: String): CatalogModel? = models.firstOrNull { it.id == id }
}

data class CatalogSnapshot(
    val catalog: ModelCatalog,
    val source: String,
    val updatedAt: String? = null,
)

data class CatalogSelection(
    val provider: CatalogProvider?,
    val model: CatalogModel?,
    val format: ApiFormat,
    val endpoint: String?,
)

/** 旧配置曾靠客户端内置默认 URL；升级后只从目录补端点，不再恢复那份 allowlist。 */
object AiSettingsMigration {
    fun resolve(saved: AiSettings, catalog: ModelCatalog?): AiSettings {
        if (saved.baseURL.isNotBlank() || catalog == null || saved.providerID in setOf("mock", "custom")) return saved
        val selection = catalog.selection(saved.providerID, saved.model, saved.apiFormat)
        val endpoint = selection.endpoint?.takeIf { it.isNotBlank() } ?: return saved
        return saved.copy(baseURL = endpoint, apiFormat = selection.format)
    }
}

class ModelCatalog(val providers: List<CatalogProvider>) {
    fun provider(id: String): CatalogProvider? = providers.firstOrNull { it.id == id }
    val withEndpoint: List<CatalogProvider>
        get() = providers.filter { !it.api.isNullOrBlank() || it.models.any { m -> m.endpoints.isNotEmpty() } }

    /** 目录选择的可测内核：模型级 v2 声明优先；旧配置格式不在受支持集合内时回到目录建议。 */
    fun selection(providerId: String, modelId: String, requestedFormat: ApiFormat): CatalogSelection {
        val provider = provider(providerId)
        val model = provider?.model(modelId)
        val formats = provider?.formatsFor(model).orEmpty()
        val format = if (requestedFormat in formats) requestedFormat else provider?.suggestedFor(model) ?: formats.firstOrNull() ?: requestedFormat
        return CatalogSelection(provider, model, format, provider?.endpoint(model, format))
    }

    companion object {
        fun parse(raw: String): ModelCatalog {
            val root = Json.parseToJsonElement(raw).jsonObject
            val providers = ArrayList<CatalogProvider>()

            fun addProvider(id: String, rawProvider: JsonElement) {
                val p = rawProvider.jsonObject
                val rawModels = p["models"] ?: return
                val providerApi = p.string("api")?.takeIf { it.isNotBlank() && it != "null" && !it.contains("\${") }
                val providerNpm = p.string("npm")?.takeIf { it.isNotBlank() && it != "null" }
                val models = when (rawModels) {
                    is JsonObject -> rawModels.mapNotNull { (mid, rawModel) ->
                        parseModel(mid, rawModel, id, providerNpm, providerApi)
                    }
                    else -> runCatching { rawModels.jsonArray }.getOrNull().orEmpty().mapNotNull { rawModel ->
                        val m = rawModel.jsonObject
                        val mid = m.string("id") ?: m.string("name") ?: return@mapNotNull null
                        parseModel(mid, rawModel, id, providerNpm, providerApi)
                    }
                }.sortedBy { it.id }
                if (models.isEmpty()) return
                val suggested = models.firstNotNullOfOrNull { it.suggestedFormat }
                    ?: ApiFormat.suggest(id, providerNpm, providerApi)
                providers += CatalogProvider(
                    id = id,
                    name = p.string("name") ?: id,
                    api = providerApi,
                    npm = providerNpm,
                    doc = p.string("doc"),
                    models = models,
                    suggestedFormat = suggested,
                )
            }

            // 官方 API 是 provider id → provider 对象；也接受 { providers: [...] } 的镜像形状。
            val nested = root["providers"]
            if (nested is JsonObject) {
                nested.forEach { (id, rawProvider) -> addProvider(id, rawProvider) }
            } else if (nested != null) {
                runCatching { nested.jsonArray }.getOrNull().orEmpty().forEach { rawProvider ->
                    val p = rawProvider.jsonObject
                    val id = p.string("id") ?: return@forEach
                    addProvider(id, rawProvider)
                }
            } else {
                root.forEach { (id, rawProvider) -> addProvider(id, rawProvider) }
            }

            return ModelCatalog(
                providers.sortedWith(
                    compareByDescending<CatalogProvider> { !it.api.isNullOrBlank() || it.models.any { m -> m.endpoints.isNotEmpty() } }
                        .thenByDescending { it.models.size }
                        .thenBy { it.name.lowercase() },
                ),
            )
        }

        private fun parseModel(
            id: String,
            rawModel: JsonElement,
            providerId: String,
            providerNpm: String?,
            providerApi: String?,
        ): CatalogModel? = runCatching {
            val m = rawModel.jsonObject
            val override = m["provider"] as? JsonObject
            val npm = override?.string("npm") ?: providerNpm
            val api = override?.string("api") ?: providerApi
            val endpoints = linkedMapOf<ApiFormat, String>()
            val rawApis = m["api"]
            if (rawApis is JsonObject) {
                rawApis.forEach { (protocol, rawEntry) ->
                    val format = protocolFormat(protocol) ?: return@forEach
                    val entry = rawEntry as? JsonObject
                    val base = entry?.string("base_url") ?: (rawEntry as? JsonPrimitive)?.contentOrNull
                    if (!base.isNullOrBlank() && !base.contains("\${")) endpoints[format] = base
                }
            }
            val recommended = m.string("recommended_api")?.let { protocolFormat(it) }
                ?: override?.string("shape")?.let { shapeFormat(it) }
            if (endpoints.isEmpty() && !api.isNullOrBlank() && !api.contains("\${") && override != null) {
                val format = recommended ?: ApiFormat.suggest(providerId, npm, api)
                endpoints[format] = api
            }
            val ordered = linkedMapOf<ApiFormat, String>()
            recommended?.let { format -> endpoints[format]?.let { ordered[format] = it } }
            endpoints.forEach { (format, base) -> if (format !in ordered) ordered[format] = base }

            val limit = m["limit"] as? JsonObject
            val cost = m["cost"] as? JsonObject
            val capabilities = m["capabilities"] as? JsonObject
            val tools = capabilities?.get("tools")
            val reasoning = capabilities?.get("reasoning") as? JsonObject
            CatalogModel(
                id = id,
                name = m.string("name") ?: id,
                toolCall = m.bool("tool_call") ?: when (tools) {
                    is JsonObject -> tools.bool("supported") ?: true
                    is JsonPrimitive -> tools.contentOrNull?.toBooleanStrictOrNull() ?: false
                    else -> false
                },
                reasoning = m.bool("reasoning") ?: reasoning?.bool("supported") ?: false,
                contextTokens = (m.long("context") ?: limit?.long("context"))?.takeIf { it > 0 },
                outputTokens = (m.long("output") ?: limit?.long("output"))?.takeIf { it > 0 },
                costInputPerMTok = m.decimal("cost_in") ?: cost?.decimal("input") ?: cost?.textPrice("input"),
                costOutputPerMTok = m.decimal("cost_out") ?: cost?.decimal("output") ?: cost?.textPrice("output"),
                endpoints = ordered,
                suggestedFormat = recommended ?: ordered.keys.firstOrNull(),
            )
        }.getOrNull()

        private fun protocolFormat(protocol: String): ApiFormat? = when (protocol) {
            "chat-completions" -> ApiFormat.OPENAI_CHAT
            "responses" -> ApiFormat.OPENAI_RESPONSES
            "messages" -> ApiFormat.ANTHROPIC
            "generate-content" -> ApiFormat.GEMINI
            else -> null
        }

        private fun shapeFormat(shape: String): ApiFormat? = when (shape) {
            "responses" -> ApiFormat.OPENAI_RESPONSES
            "completions" -> ApiFormat.OPENAI_CHAT
            else -> null
        }

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
        private fun JsonObject.bool(key: String): Boolean? = string(key)?.toBooleanStrictOrNull()
        private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
        private fun JsonObject.decimal(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
        private fun JsonObject.textPrice(direction: String): Double? {
            val text = this["text"] as? JsonObject ?: return null
            val entry = text[direction]
            return when (entry) {
                is JsonPrimitive -> entry.doubleOrNull
                is JsonObject -> entry.decimal("price")
                else -> null
            }
        }
    }
}

private val JsonPrimitive.contentOrNull: String?
    get() = if (this is JsonNull) null else content

object ModelCatalogStore {
    private const val RESOURCE = "/models/models-dev.json"
    // v2 的每个模型直接声明 protocol + base_url；只取 chat，避免把图像/嵌入模型混进 agent 配置。
    private const val URL = "https://models.dev/_experimental_v2.0_api-chat.json"

    private fun cacheFile(home: File): File = File(home, ".cache/canopy/models-dev.json")

    fun bundled(): ModelCatalog? = runCatching {
        val stream = ModelCatalogStore::class.java.getResourceAsStream(RESOURCE)
            ?: return@runCatching null
        stream.bufferedReader(Charsets.UTF_8).use { ModelCatalog.parse(it.readText()) }
            .takeIf { it.providers.isNotEmpty() }
    }.getOrNull()

    fun load(home: File): CatalogSnapshot {
        val cached = cacheFile(home)
        if (cached.isFile) {
            runCatching { ModelCatalog.parse(cached.readText()) }.getOrNull()
                ?.takeIf { it.providers.isNotEmpty() }?.let {
                return CatalogSnapshot(it, "cache", Instant.ofEpochMilli(cached.lastModified()).toString())
            }
        }
        return bundled()?.let { CatalogSnapshot(it, "bundled") } ?: CatalogSnapshot(ModelCatalog(emptyList()), "missing")
    }

    /** 成功才写缓存并返回新快照；失败由调用方如实提示，快照继续可用。 */
    fun refresh(home: File, url: String = URL): Result<ModelCatalog> = runCatching {
        val conn = URI.create(url).toURL().openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Accept-Encoding", "gzip")
            val rawStream = if (conn.responseCode !in 200..299) conn.errorStream else conn.inputStream
            val stream = rawStream?.let {
                if (conn.contentEncoding?.contains("gzip", ignoreCase = true) == true) GZIPInputStream(it) else it
            }
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (conn.responseCode !in 200..299) error("models.dev HTTP ${conn.responseCode}")
            val catalog = ModelCatalog.parse(text)
            if (catalog.providers.isEmpty()) error("models.dev returned an empty catalog")
            val target = cacheFile(home)
            target.parentFile?.mkdirs()
            val tmp = Files.createTempFile(target.parentFile.toPath(), "models-dev", ".tmp")
            try {
                Files.writeString(tmp, text, Charsets.UTF_8)
                try {
                    Files.move(tmp, target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                    Files.move(tmp, target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                Files.deleteIfExists(tmp)
            }
            catalog
        } finally {
            conn.disconnect()
        }
    }
}
