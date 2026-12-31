package canopy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import canopy.ai.AiEventKind
import canopy.ai.AiLogEntry
import canopy.ai.AiOperationKind
import canopy.ai.AiOperationStatus
import java.time.Instant
import java.time.ZoneId

private data class AiOperationGroup(
    val id: String,
    val kind: AiOperationKind,
    val scope: String,
    val title: String,
    val status: AiOperationStatus,
    val entries: List<AiLogEntry>,
)

/** 只读 AI 活动日志：没有输入框、发送或模型调用，不是独立 AI 助手入口。 */
@Composable
fun AiActivitySheet(model: AppModel, present: Boolean) {
    val entries by model.aiOperations.entries.collectAsState()
    var filter by remember { mutableStateOf<AiOperationStatus?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    val groups = remember(entries, filter) {
        entries.groupBy { it.operationId }.map { (id, rows) ->
            AiOperationGroup(id, rows.last().kind, rows.last().scope, rows.last().title, rows.last().status, rows)
        }.filter { group -> filter == null || group.status == filter }.asReversed()
    }

    SheetPresence(present = present, onDismissRequest = model::closeAiLog) { motion ->
        SheetSurface(Modifier.fillMaxWidth(0.74f).fillMaxHeight(0.86f), motion) {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(L10n.t("cmp.ai.logTitle"), style = Type.title)
                        Text(L10n.t("cmp.ai.logSession"), style = Type.micro, color = Palette.TextTertiary)
                    }
                    FluentButton(L10n.t("cmp.ai.logClear"), onClick = model.aiOperations::clear, icon = FluentIcon.Delete)
                    Spacer(Modifier.width(Space.sm))
                    FluentButton(L10n.t("common.close"), onClick = model::closeAiLog)
                }
                Spacer(Modifier.height(Space.md))
                val options = listOf("ALL" to L10n.t("cmp.ai.logAll")) + AiOperationStatus.entries.map { it.name to statusLabel(it) }
                FluentDropdown(
                    options = options,
                    selectedKey = filter?.name ?: "ALL",
                    placeholder = L10n.t("cmp.ai.logAll"),
                    onSelect = { key -> filter = AiOperationStatus.entries.firstOrNull { it.name == key } },
                    modifier = Modifier.width(220.dp),
                )
                Spacer(Modifier.height(Space.md))
                if (groups.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(L10n.t("cmp.ai.logEmpty"), style = Type.body, color = Palette.TextSecondary)
                    }
                } else {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                        items(groups, key = { it.id }) { group ->
                            GlassCard(Modifier.fillMaxWidth().padding(bottom = Space.sm), interactive = true, onClick = {
                                expanded = if (expanded == group.id) null else group.id
                            }) {
                                Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(kindLabel(group.kind), style = Type.micro, color = Palette.TextSecondary, modifier = Modifier.weight(1f))
                                        StatusPill(group.status)
                                    }
                                    Text(group.title, style = Type.section)
                                    if (group.scope.isNotBlank()) Text(group.scope, style = Type.label, color = Palette.TextSecondary)
                                    val meta = group.entries.last().let { listOfNotNull(it.backend, it.provider, it.model).joinToString(" · ") }
                                    if (meta.isNotBlank()) Text(meta, style = Type.micro, color = Palette.TextTertiary)
                                    if (expanded == group.id) {
                                        Spacer(Modifier.height(Space.xs))
                                        group.entries.forEach { AiLogRow(it) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(status: AiOperationStatus) {
    val color = when (status) {
        AiOperationStatus.SUCCEEDED -> Palette.GreenText
        AiOperationStatus.FAILED -> Palette.RedText
        AiOperationStatus.CANCELLED -> Palette.AmberText
        AiOperationStatus.DEGRADED -> Palette.AmberText
        AiOperationStatus.RUNNING -> Palette.AccentText
    }
    Text(
        statusLabel(status),
        style = Type.micro.copy(color = color),
        modifier = Modifier.clip(RoundedCornerShape(Radius.chip)).background(color.copy(alpha = 0.12f)).padding(horizontal = Space.sm, vertical = 2.dp),
    )
}

@Composable
private fun AiLogRow(entry: AiLogEntry) {
    val time = Instant.ofEpochMilli(entry.timestamp).atZone(ZoneId.systemDefault()).toLocalTime().toString()
    Column(Modifier.fillMaxWidth().padding(top = Space.xs), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        // 事件名来自 entry.event（title 是任务名——此前拿 title 去对事件表，从来对不上，行首一直显示的是任务名）
        Text(listOfNotNull(time, eventLabel(entry.event)).joinToString(" · "), style = Type.micro, color = Palette.TextTertiary)
        MarkdownText(entry.message, style = Type.micro)
        entry.detail?.takeIf { it.isNotBlank() }?.let { detail ->
            Text(
                detail,
                style = Type.micro.copy(fontFamily = FontFamily.Monospace),
                color = Palette.TextSecondary,
                modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
            )
        }
    }
}

private fun kindLabel(kind: AiOperationKind): String = when (kind) {
    AiOperationKind.DEEP_UPDATE -> L10n.t("update.deepWord")
    AiOperationKind.CODEGRAPH -> L10n.t("nav.graph")
    AiOperationKind.ARCHITECTURE -> L10n.t("nav.arch")
    AiOperationKind.BRIEF -> L10n.t("detail.brief")
    AiOperationKind.CONNECTIVITY_TEST -> L10n.t("cmp.ai.test")
    AiOperationKind.MILESTONE -> L10n.t("ms.page.title")
    AiOperationKind.AGENT -> "AI"
}

private fun statusLabel(status: AiOperationStatus): String = L10n.t(
    when (status) {
        AiOperationStatus.RUNNING -> "cmp.ai.status.running"
        AiOperationStatus.SUCCEEDED -> "cmp.ai.status.succeeded"
        AiOperationStatus.FAILED -> "cmp.ai.status.failed"
        AiOperationStatus.CANCELLED -> "cmp.ai.status.cancelled"
        AiOperationStatus.DEGRADED -> "cmp.ai.status.degraded"
    },
)

/** 事件名的译法（活动日志单与画布 Agent 子组件共用一份）；不是事件类别名 = null。 */
internal fun eventLabel(raw: String?): String? {
    val kind = AiEventKind.entries.firstOrNull { it.name == raw } ?: return null
    return L10n.t(
        when (kind) {
            AiEventKind.STARTED -> "cmp.ai.event.started"
            AiEventKind.MODEL_CALL -> "cmp.ai.event.modelCall"
            AiEventKind.TOOL_STARTED -> "cmp.ai.event.toolStarted"
            AiEventKind.TOOL_FINISHED -> "cmp.ai.event.toolFinished"
            AiEventKind.ASSISTANT_TEXT -> "cmp.ai.event.assistantText"
            AiEventKind.PROGRESS -> "cmp.ai.event.progress"
            AiEventKind.ERROR -> "cmp.ai.event.error"
            AiEventKind.CANCELLED -> "cmp.ai.event.cancelled"
            AiEventKind.FINISHED -> "cmp.ai.event.finished"
        },
    )
}
