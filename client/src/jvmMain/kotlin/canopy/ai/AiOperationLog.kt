package canopy.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

enum class AiOperationKind { DEEP_UPDATE, CODEGRAPH, ARCHITECTURE, BRIEF, CONNECTIVITY_TEST, MILESTONE, AGENT }
enum class AiOperationStatus { RUNNING, SUCCEEDED, FAILED, CANCELLED, DEGRADED }
enum class AiEventKind { STARTED, MODEL_CALL, TOOL_STARTED, TOOL_FINISHED, ASSISTANT_TEXT, PROGRESS, ERROR, CANCELLED, FINISHED }

data class AiEvent(
    val kind: AiEventKind,
    val message: String,
    val detail: String? = null,
    val toolName: String? = null,
    val backend: String? = null,
    val provider: String? = null,
    val model: String? = null,
)

fun interface AiEventSink {
    fun emit(event: AiEvent)
}

data class AiLogEntry(
    val id: Long,
    val operationId: String,
    val kind: AiOperationKind,
    val scope: String,
    val status: AiOperationStatus,
    val timestamp: Long,
    val title: String,
    val message: String,
    val detail: String? = null,
    val backend: String? = null,
    val provider: String? = null,
    val model: String? = null,
    val toolName: String? = null,
    val durationMs: Long? = null,
    /** 事件类别名（[AiEventKind]）；[title] 是任务名，不是事件——此前类别没落进条目，日志行只能显示任务名。 */
    val event: String? = null,
)

/**
 * 进程级 AI 操作日志。prompt、工具输出与模型回答都属于业务数据，客户端零业务写入，
 * 因此这里只做有界内存记录；重启清空，持久审计必须由引擎另开 journal 命令。
 */
class AiOperationStore(private val maxEntries: Int = 500) {
    private data class OperationMeta(
        val startedAt: Long,
        val kind: AiOperationKind,
        val scope: String,
        val title: String,
        val backend: String?,
        val provider: String?,
        val model: String?,
    )

    private val ids = AtomicLong(1)
    private val operations = ConcurrentHashMap<String, OperationMeta>()
    private val _entries = MutableStateFlow<List<AiLogEntry>>(emptyList())
    val entries: StateFlow<List<AiLogEntry>> = _entries.asStateFlow()

    fun begin(
        kind: AiOperationKind,
        scope: String,
        title: String,
        backend: String? = null,
        provider: String? = null,
        model: String? = null,
    ): String {
        val id = "ai-${ids.getAndIncrement()}"
        operations[id] = OperationMeta(System.currentTimeMillis(), kind, scope, title, backend, provider, model)
        append(
            AiLogEntry(
                id = ids.getAndIncrement(),
                operationId = id,
                kind = kind,
                scope = scope,
                status = AiOperationStatus.RUNNING,
                timestamp = System.currentTimeMillis(),
                title = title,
                message = "开始",
                backend = backend,
                provider = provider,
                model = model,
                event = AiEventKind.STARTED.name,
            ),
        )
        return id
    }

    fun record(operationId: String, event: AiEvent) {
        var meta = operations[operationId]
        if (meta != null && (event.backend != null || event.provider != null || event.model != null)) {
            meta = meta.copy(
                backend = event.backend ?: meta.backend,
                provider = event.provider ?: meta.provider,
                model = event.model ?: meta.model,
            )
            operations[operationId] = meta
        }
        val status = when (event.kind) {
            AiEventKind.ERROR -> AiOperationStatus.FAILED
            AiEventKind.CANCELLED -> AiOperationStatus.CANCELLED
            else -> AiOperationStatus.RUNNING
        }
        append(
            AiLogEntry(
                id = ids.getAndIncrement(),
                operationId = operationId,
                kind = meta?.kind ?: AiOperationKind.AGENT,
                scope = meta?.scope.orEmpty(),
                status = status,
                timestamp = System.currentTimeMillis(),
                // 线程标题始终沿用 begin 的任务名；事件类型属于日志分类，不该顶替任务标题
                title = meta?.title?.takeIf { it.isNotBlank() } ?: event.kind.name,
                message = event.message,
                detail = event.detail,
                backend = meta?.backend,
                provider = meta?.provider,
                model = meta?.model,
                toolName = event.toolName,
                event = event.kind.name,
            ),
        )
    }

    fun finish(
        operationId: String,
        status: AiOperationStatus,
        message: String,
        detail: String? = null,
    ) {
        val meta = operations.remove(operationId)
        val duration = meta?.let { System.currentTimeMillis() - it.startedAt }
        append(
            AiLogEntry(
                id = ids.getAndIncrement(),
                operationId = operationId,
                kind = meta?.kind ?: AiOperationKind.AGENT,
                scope = meta?.scope.orEmpty(),
                status = status,
                timestamp = System.currentTimeMillis(),
                title = meta?.title.orEmpty(),
                message = message,
                detail = detail,
                backend = meta?.backend,
                provider = meta?.provider,
                model = meta?.model,
                durationMs = duration,
                event = (if (status == AiOperationStatus.CANCELLED) AiEventKind.CANCELLED else AiEventKind.FINISHED).name,
            ),
        )
    }

    fun clear() {
        operations.clear()
        _entries.value = emptyList()
    }

    private fun append(entry: AiLogEntry) {
        val safe = entry.copy(
            scope = redact(entry.scope),
            title = redact(entry.title),
            message = redact(entry.message).take(MAX_MESSAGE),
            detail = entry.detail?.let { redact(it).take(MAX_DETAIL) },
            backend = entry.backend?.let(::redact),
            provider = entry.provider?.let(::redact),
            model = entry.model?.let(::redact),
            toolName = entry.toolName?.let(::redact),
        )
        _entries.update { previous -> (previous + safe).takeLast(maxEntries) }
    }

    companion object {
        private const val MAX_MESSAGE = 1_000
        private const val MAX_DETAIL = 4_000
        private val authField = Regex("(?i)(authorization)\\s*[:=]\\s*(?:bearer\\s+)?([^\\s,;]+)")
        private val jsonSecret = Regex("(?i)(\"(?:api[_-]?key|token|authorization|secret|password)\"\\s*:\\s*\")[^\"]*(\")")
        private val secretField = Regex("(?i)(api[_-]?key|token|secret|password)\\s*[:=]\\s*([^\\s,;]+)")
        private val bearer = Regex("(?i)bearer\\s+[A-Za-z0-9._~+/-]+=*")
        private val urlCreds = Regex("(https?://)[^/@\\s]+:[^/@\\s]+@")

        fun redact(raw: String): String = raw
            .replace(jsonSecret, "$1[REDACTED]$2")
            .replace(authField, "$1=[REDACTED]")
            .replace(secretField, "$1=[REDACTED]")
            .replace(bearer, "Bearer [REDACTED]")
            .replace(urlCreds, "$1[REDACTED]@")
    }
}
