// DesktopV4Palette.kt —— 设计稿内容条上的「跳转 / 操作 Ctrl+K」命令胶囊：可搜索的命令 + 仓库跳转面板。
//
// 【为什么做成真功能】设计稿把内容条命令胶囊当快捷入口；放一个不响应的装饰胶囊不符合桌面客户端纪律。
// 命令与仓库筛选是纯函数 [paletteEntries]（DesktopV4Test 直测），视图只做搜索框、列表与执行回调。
// 打开方式：内容条胶囊按钮 / AWT 层 Ctrl+K（Main 的 DesktopBridge 转发）/ Esc 或点遮罩关闭。

package canopy.ui.desktop

import canopy.ui.D4Edge
import canopy.ui.d4Edge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import canopy.engine.Project
import canopy.ui.AppModel
import canopy.ui.FluentIcon
import canopy.ui.IconBox
import canopy.ui.L10n
import canopy.ui.overlayAppear
import canopy.ui.overlayAppearLayer
import canopy.ui.Motion
import canopy.ui.OverlayOpen
import canopy.ui.Palette
import canopy.ui.Radius
import canopy.ui.Space
import canopy.ui.Type
import canopy.ui.briefTask

sealed interface PaletteEntry {
    val key: String
    data class Action(val id: String, val label: String, val icon: FluentIcon) : PaletteEntry {
        override val key: String get() = "action:$id"
    }
    data class Repo(val name: String, val subtitle: String) : PaletteEntry {
        override val key: String get() = "repo:$name"
    }
}

private data class PaletteActionDef(val id: String, val label: String, val icon: FluentIcon)

private fun actionDefs(): List<PaletteActionDef> = listOf(
    PaletteActionDef("overview", L10n.t("cmp.d4.nav.overview"), FluentIcon.Home),
    PaletteActionDef("milestones", L10n.t("nav.milestones"), FluentIcon.Target),
    PaletteActionDef("scan", L10n.t("cmp.d4.addScan"), FluentIcon.Scan),
    PaletteActionDef("brief", L10n.t("brief.button"), FluentIcon.Sparkle),
    PaletteActionDef("refresh", L10n.t("toolbar.refresh"), FluentIcon.ArrowSync),
    PaletteActionDef("bulk-shallow", L10n.t("update.shallowAll"), FluentIcon.ArrowSync),
    PaletteActionDef("bulk-deep", L10n.t("update.deepAll"), FluentIcon.Sparkle),
    PaletteActionDef("prefs-agent", L10n.t("cmp.d4.prefs.agent"), FluentIcon.Bot),
    PaletteActionDef("prefs-appearance", L10n.t("cmp.d4.prefs.appearance"), FluentIcon.Sparkle),
    PaletteActionDef("prefs-credits", L10n.t("settings.openSource"), FluentIcon.ChatHelp),
    PaletteActionDef("ai-log", L10n.t("cmp.ai.logTitle"), FluentIcon.History),
)

/** 查询为空：先列动作、再列仓库（最多 8 个匹配）；否则按标题/仓库名/分支过滤。 */
fun paletteEntries(projects: List<Project>, query: String, maxRepos: Int = 8): List<PaletteEntry> {
    val q = query.trim().lowercase()
    val actions = actionDefs()
        .filter { q.isEmpty() || it.label.lowercase().contains(q) || it.id.contains(q) }
        .map { PaletteEntry.Action(it.id, it.label, it.icon) }
    val repos = projects
        .filter { q.isEmpty() || repoMatches(it, q) }
        .take(maxRepos)
        .map { p ->
            PaletteEntry.Repo(
                name = p.name,
                subtitle = listOfNotNull(
                    p.currentBranch?.takeIf { b -> b.isNotBlank() },
                    if (p.isReadable) null else "读不出来",
                ).joinToString(" · ").ifBlank { p.path },
            )
        }
    return actions + repos
}

@Composable
fun DesktopCommandPalette(
    open: Boolean,
    model: AppModel,
    projects: List<Project>,
    onDismiss: () -> Unit,
    onOverview: () -> Unit,
    onMilestones: () -> Unit,
    onRepo: (String) -> Unit,
    onPrefs: (PrefsTab) -> Unit,
) {
    if (!open) return
    // 场景内叠加层：打开期间登记，图谱页的 WebView 让位（否则面板压到它矩形上的部分被盖住，见 SceneOverlays）
    OverlayOpen()
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // 入场：首帧预热再淡入 + 上浮（见 OverlayMotion）——原先没有入场，面板硬蹦出来
    val appear = overlayAppear(warmUp = true)
    val entries = remember(projects, query, L10n.language) { paletteEntries(projects, query) }
    val scrimInteraction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) {
                    onDismiss(); true
                } else false
            },
    ) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = appear.value }.background(Palette.Scrim)
                .clickable(interactionSource = scrimInteraction, indication = null, onClick = onDismiss),
        )
        // 面板卡是外框（默认留白 24）
        D4Card(
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 72.dp).width(560.dp).overlayAppearLayer(appear),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBox(FluentIcon.Search, size = 16.dp, tint = Palette.AccentText)
                Spacer(Modifier.width(Space.sm))
                D4TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    placeholder = L10n.t("cmp.d4.palette.search"),
                )
                Spacer(Modifier.width(Space.sm))
                // 关闭提示是键帽（控件），不是躺在卡上的裸文字
                D4Keycap("Esc")
            }
            if (entries.isEmpty()) {
                D4EmptyNote(L10n.t("cmp.d4.palette.empty"))
            } else {
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    items(entries, key = { it.key }) { entry ->
                        PaletteRow(entry) {
                            when (entry) {
                                is PaletteEntry.Repo -> {
                                    onDismiss(); onRepo(entry.name)
                                }
                                is PaletteEntry.Action -> {
                                    onDismiss()
                                    when (entry.id) {
                                        "overview" -> onOverview()
                                        "milestones" -> onMilestones()
                                        "scan" -> model.openScanSheet(false)
                                        "brief" -> model.openAgent(briefTask(null), L10n.t("brief.button"))
                                        "refresh" -> model.refreshAll()
                                        "bulk-shallow" -> model.requestBulkUpdate(false)
                                        "bulk-deep" -> model.requestBulkUpdate(true)
                                        "prefs-agent" -> onPrefs(PrefsTab.AGENT)
                                        "prefs-appearance" -> onPrefs(PrefsTab.APPEARANCE)
                                        "prefs-credits" -> onPrefs(PrefsTab.CREDITS)
                                        "ai-log" -> model.openAiLog()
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
private fun PaletteRow(entry: PaletteEntry, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(Radius.tile)
    // 候选行是可点的行 = 控件
    Row(
        Modifier.fillMaxWidth().d4Edge(D4Edge.CONTROL).clip(shape)
            .background(if (entry is PaletteEntry.Repo) Palette.Inlay else Palette.Card)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = Space.md, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (entry) {
            is PaletteEntry.Action -> {
                IconBox(entry.icon, size = 16.dp, tint = Palette.AccentText)
                Spacer(Modifier.width(Space.sm))
                Text(entry.label, style = Type.body.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            is PaletteEntry.Repo -> {
                IconBox(FluentIcon.Folder, size = 16.dp, tint = Palette.TextSecondary)
                Spacer(Modifier.width(Space.sm))
                Column(Modifier.weight(1f)) {
                    Text(entry.name, style = Type.body.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(entry.subtitle, style = Type.micro, color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconBox(FluentIcon.ChevronRight, size = 14.dp, tint = Palette.TextTertiary)
            }
        }
    }
}
