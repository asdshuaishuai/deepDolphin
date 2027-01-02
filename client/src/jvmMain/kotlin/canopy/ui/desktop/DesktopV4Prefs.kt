// DesktopV4Prefs.kt —— 偏好设置窗口（窗口内模态；四分类：Agent 与执行 / 外观 / 通用 / 开源感谢）。
//
// 【视觉契约】866×610 设计稿模态、180dp 左分类栏、四列 14 主题材质缩略图、Agent 单列表（内置默认永远第一）、
// 开源感谢 2 列 10 张许可卡 + 查看完整许可。主题/字体/圆角/材质全部走令牌；不手写固定色值。
// 【数据纪律】Agent 探测仍走 AcpRegistry + discoverInstalledAcpAgents（只探测，不自动安装）；API Key 只进
// 平台安全存储（AiSettingsPane 原位复用）；ConfStore 只写配置键；所有失败（写盘/注册表）如实提示。

package canopy.ui.desktop

import canopy.ui.D4Edge
import canopy.ui.d4Edge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import canopy.ui.overlayAppear
import canopy.ui.overlayAppearLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import canopy.agent.ACP_REGISTRY_URL
import canopy.agent.AcpAgentInfo
import canopy.agent.AcpPermissionMode
import canopy.agent.AcpRegistry
import canopy.agent.AcpStatus
import canopy.agent.AgentRackEntry
import canopy.agent.BUILTIN_AGENT_ID
import canopy.agent.buildAgentRack
import canopy.agent.discoverInstalledAcpAgents
import canopy.agent.installHints
import canopy.agent.migrateLegacyAgentSelection
import canopy.agent.permissionKey
import canopy.agent.resolveSelectedAgent
import canopy.sysint.SysInt
import canopy.ui.OverlayOpen
import canopy.ui.AiSettingsPane
import canopy.ui.AppLanguage
import canopy.ui.AppModel
import canopy.ui.ConfStore
import canopy.ui.DocKind
import canopy.ui.FluentIcon
import canopy.ui.IconBox
import canopy.ui.L10n
import canopy.ui.MarkdownText
import canopy.ui.Material
import canopy.ui.Motion
import canopy.ui.Palette
import canopy.ui.Radius
import canopy.ui.SchedulePane
import canopy.ui.Skin
import canopy.ui.Skins
import canopy.ui.Space
import canopy.ui.Type
import canopy.ui.animateTone
import canopy.ui.toneFill
import canopy.ui.toneStroke
import canopy.ui.autostartEntry
import canopy.ui.fluentSwitchColors
import canopy.ui.skinGloss
import canopy.ui.skinShadow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class PrefsTab(val titleKey: String, val icon: FluentIcon) {
    AGENT("cmp.d4.prefs.agent", FluentIcon.Bot),
    APPEARANCE("cmp.d4.prefs.appearance", FluentIcon.Sparkle),
    GENERAL("settings.general", FluentIcon.Settings),
    CREDITS("settings.openSource", FluentIcon.ChatHelp),
}

/** 当前默认 Agent 展示名（内置 → Canopy Agent；ACP → 注册表名）。画布 Rail 与内容条共用同一口径。 */
internal fun currentAgentLabel(): String {
    val id = ConfStore.readKey("agent.default") ?: BUILTIN_AGENT_ID
    return if (id == BUILTIN_AGENT_ID) "Canopy Agent" else AcpRegistry.load().byId(id)?.name ?: id
}

private fun browseUrl(url: String) {
    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
}

private fun copyText(text: String): Boolean = runCatching {
    java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(text), null)
}.isSuccess

@Composable
fun DesktopPrefsOverlay(
    model: AppModel,
    onDismiss: () -> Unit,
    initialTab: PrefsTab = PrefsTab.AGENT,
) {
    // 场景内叠加层：开着期间登记，图谱页的 WebView 让位（见 SceneOverlays）
    OverlayOpen()
    var tab by remember(initialTab) { mutableStateOf(initialTab) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // 入场：首帧预热再淡入 + 上浮（见 OverlayMotion）。模态内容重、首帧冷，不预热的话 260ms 的淡入整段被首帧吞掉
    val appear = overlayAppear(warmUp = true)
    val scrimInteraction = remember { MutableInteractionSource() }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) {
                    onDismiss(); true
                } else false
            }
            .focusRequester(focus)
            .focusable(),
    ) {
        val modalW = minOf(maxWidth * 0.94f, DesktopDims.PrefsWidthMax.dp)
        val modalH = minOf(maxHeight * 0.86f, DesktopDims.PrefsHeightMax.dp)
        Box(
            // 遮罩跟模态一起淡入：遮罩先蹦出来、模态迟半秒才到，就是「卡顿」的观感来源之一
            Modifier.fillMaxSize().graphicsLayer { alpha = appear.value }.background(Palette.Scrim)
                .clickable(interactionSource = scrimInteraction, indication = null, onClick = onDismiss),
        )
        val shape = RoundedCornerShape(Radius.overlay)
        val glassy = d4SkinFlavor().isGlassy()
        // 偏好模态 = 留白纪律的外框（d4Edge 放在 clip / border 之前）：里面的文字到模态描边 ≥ 24；
        // 左分类栏是「条」（≥ 12），页签项是控件；右侧内容列自己是外框（左沿 = 分类栏分隔线）
        Row(
            Modifier
                .align(Alignment.Center)
                .width(modalW)
                .height(modalH)
                .testTag("desktop-prefs-modal")
                .d4Edge(D4Edge.FRAME)
                .overlayAppearLayer(appear)
                .pointerInput(Unit) { detectTapGestures { } }
                .skinShadow(Radius.overlay)
                .clip(shape)
                .background(if (glassy) Palette.Popover else Palette.Panel)
                .skinGloss(Radius.overlay)
                .border(Material.borderWidth, Palette.StrokeHover, shape),
        ) {
            // ── 左分类栏（180dp）──
            Column(
                Modifier.width(DesktopDims.PrefsRail.dp).fillMaxHeight().d4Edge(D4Edge.INNER).background(if (glassy) Palette.Popover else Palette.Panel)
                    .padding(horizontal = Space.md, vertical = Space.lg),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BrandMark(size = 18.dp)
                    Spacer(Modifier.width(Space.sm))
                    Column(Modifier.weight(1f)) {
                        Text(L10n.t("cmp.d4.prefs.title"), style = Type.label.copy(fontWeight = FontWeight.Bold, lineHeight = 16.sp))
                        Text(L10n.t("cmp.d4.prefs.subtitle"), style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(Space.md))
                PrefsTab.entries.forEach { item ->
                    PrefsTabItem(item, selected = tab == item, onClick = { tab = item })
                }
                Spacer(Modifier.weight(1f))
                Text("Sylva · Cambium", style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary)
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(Palette.Stroke))
            Column(Modifier.weight(1f).fillMaxHeight().d4Edge(D4Edge.FRAME).background(if (glassy) Palette.BgBase else Color.Transparent)) {
                Row(
                    Modifier.fillMaxWidth().height(36.dp).padding(horizontal = Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    D4ToolButton(FluentIcon.Dismiss, onClick = onDismiss, description = L10n.t("common.close"), size = 28.dp)
                }
                ContentFadeEnter(tab, Modifier.weight(1f).fillMaxWidth()) {
                    when (tab) {
                        PrefsTab.AGENT -> AgentPrefsPane(model)
                        PrefsTab.APPEARANCE -> AppearancePrefsPane()
                        PrefsTab.GENERAL -> GeneralPrefsPane(model)
                        PrefsTab.CREDITS -> CreditsPrefsPane()
                    }
                }
            }
        }
    }
}

@Composable
private fun PrefsTabItem(tab: PrefsTab, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 底色 / 描边走绘制期动画（120ms easeOut）：切换页签不硬闪，逐帧不重组
    val bg = animateTone(
        when {
            selected -> Palette.Accent.copy(alpha = 0.16f)
            hovered -> Palette.RowSurface
            else -> Color.Transparent
        },
        label = "prefsTabBg",
    )
    val stroke = animateTone(if (selected) Palette.Accent.copy(alpha = 0.32f) else Color.Transparent, label = "prefsTabStroke")
    Row(
        Modifier
            .d4Edge(D4Edge.CONTROL)
            .fillMaxWidth()
            .height(30.dp)
            .toneFill(bg, Radius.controlLg)
            .toneStroke(stroke, Material.borderWidth, Radius.controlLg)
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                this.selected = selected
            }
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBox(tab.icon, size = 15.dp, tint = if (selected) Palette.AccentText else Palette.TextSecondary)
        Spacer(Modifier.width(Space.sm))
        Text(
            L10n.t(tab.titleKey),
            style = Type.label.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) Palette.TextPrimary else Palette.TextSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 单选圆点（设计稿用真正的 radio 圆环而非勾形）。 */
@Composable
internal fun RadioDot(selected: Boolean, enabled: Boolean = true, size: Dp = 16.dp) {
    val col = when {
        !enabled -> Palette.TextTertiary.copy(alpha = 0.5f)
        selected -> Palette.Accent
        else -> Palette.TextTertiary
    }
    Canvas(Modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val r = this.size.width / 2f - 1.dp.toPx()
        drawCircle(col, radius = r, center = Offset(cx, cy), style = Stroke(1.5.dp.toPx()))
        if (selected) drawCircle(col, radius = r * 0.48f, center = Offset(cx, cy))
    }
}

// ══════════════════ Agent 与执行 ══════════════════

private enum class AgentSubView { MAIN, REGISTRY, MODEL_CONFIG }

@Composable
private fun AgentPrefsPane(model: AppModel) {
    var detected by remember { mutableStateOf<List<AcpAgentInfo>?>(null) }
    var registry by remember { mutableStateOf<AcpRegistry?>(null) }
    var selectedId by remember { mutableStateOf(BUILTIN_AGENT_ID) }
    var reloadTick by remember { mutableStateOf(0) }
    var view by remember { mutableStateOf(AgentSubView.MAIN) }
    var registryQuery by remember { mutableStateOf("") }
    var copiedId by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(reloadTick) {
        val loaded = withContext(Dispatchers.IO) {
            val reg = AcpRegistry.load()
            val found = discoverInstalledAcpAgents(registry = reg)
            val saved = ConfStore.readKey("agent.default")
            val chosen = if (saved == null) {
                val migrated = migrateLegacyAgentSelection(
                    ConfStore.readKey("ai.agentBackend"),
                    ConfStore.readKey("ai.systemAgentId"),
                    found.filter { it.status == AcpStatus.READY }.map { it.id }.toSet(),
                )
                ConfStore.writeKey("agent.default", migrated)
                migrated
            } else saved
            Triple(found, chosen, reg)
        }
        detected = loaded.first
        selectedId = loaded.second
        registry = loaded.third
    }
    val rack = remember(detected) { buildAgentRack(detected.orEmpty()) }
    val selected = resolveSelectedAgent(rack, selectedId)
    val readyCount = detected.orEmpty().count { it.status == AcpStatus.READY }
    fun setDefault(id: String) {
        selectedId = id
        scope.launch(Dispatchers.IO) { ConfStore.writeKey("agent.default", id) }
    }

    when (view) {
        AgentSubView.REGISTRY -> AgentRegistryView(
            registry = registry,
            detected = detected.orEmpty(),
            query = registryQuery,
            onQuery = { registryQuery = it },
            copiedId = copiedId,
            onCopy = { hints ->
                if (copyText(hints.first())) copiedId = hints.first()
            },
            onBack = { view = AgentSubView.MAIN },
            onReload = { detected = null; reloadTick++ },
        )
        AgentSubView.MODEL_CONFIG -> AgentModelConfigView(model, onBack = { view = AgentSubView.MAIN })
        AgentSubView.MAIN -> Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = Space.xxl, end = Space.xxl, bottom = Space.xxl),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(L10n.t("cmp.d4.prefs.agent"), style = Type.title.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold))
                    Spacer(Modifier.height(2.dp))
                    Text(L10n.t("cmp.d4.agent.acpNoteV4"), style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextSecondary)
                }
                Spacer(Modifier.width(Space.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
                    D4PillButton(
                        L10n.t("cmp.d4.agent.browseRegistry", registry?.agents?.size ?: 46),
                        { view = AgentSubView.REGISTRY },
                        icon = FluentIcon.Globe,
                    )
                    D4PillButton(
                        L10n.t("cmp.d4.agent.reprobe"),
                        { detected = null; reloadTick++ },
                        icon = FluentIcon.ArrowSync,
                    )
                }
            }
            Spacer(Modifier.height(Space.xs))

            BuiltinAgentCard(
                selected = selected.id == BUILTIN_AGENT_ID,
                onSelect = { setDefault(BUILTIN_AGENT_ID) },
                onOpenModelConfig = { view = AgentSubView.MODEL_CONFIG },
            )

            Spacer(Modifier.height(Space.xs))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(L10n.t("cmp.d4.agent.acpDetectedV4"), style = Type.card.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold))
                Spacer(Modifier.weight(1f))
                if (detected == null) {
                    D4LiveDot(Palette.Accent, size = 6.dp, active = true)
                    Spacer(Modifier.width(Space.xs))
                    Text(L10n.t("cmp.d4.agent.probing"), style = Type.label, color = Palette.TextSecondary)
                } else {
                    Text("${L10n.t("cmp.d4.agent.ready")} $readyCount / ${detected!!.size}", style = Type.label, color = Palette.TextTertiary)
                }
            }
            when {
                detected == null -> D4EmptyNote(L10n.t("cmp.d4.agent.probing"))
                detected!!.isEmpty() -> D4EmptyNote(L10n.t("cmp.d4.agent.none"))
                else -> rack.drop(1).forEach { entry ->
                    AcpAgentCard(
                        entry = entry,
                        selected = selected.id == entry.id,
                        onSelect = if (entry.selectable) ({ setDefault(entry.id) }) else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun BuiltinAgentCard(
    selected: Boolean,
    onSelect: () -> Unit,
    onOpenModelConfig: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var allowWrites by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        allowWrites = withContext(Dispatchers.IO) { ConfStore.readKey("ai.systemAgentAllowWrites") == "true" }
    }
    fun pickWrites(v: Boolean) {
        allowWrites = v
        scope.launch(Dispatchers.IO) { ConfStore.writeKey("ai.systemAgentAllowWrites", v.toString()) }
    }
    D4Card(
        Modifier.fillMaxWidth(),
        onClick = onSelect,
        highlighted = selected,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RadioDot(selected = selected)
            Spacer(Modifier.width(Space.sm))
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(Radius.controlLg)).background(Palette.Accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) { IconBox(FluentIcon.Bot, size = 18.dp, tint = Palette.AccentText) }
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Canopy Agent", style = Type.card.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                    Spacer(Modifier.width(Space.sm))
                    D4Tag(L10n.t("cmp.d4.agent.defaultTag"), Palette.Accent, solid = true)
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(999.dp)).background(Palette.Green))
                    Spacer(Modifier.width(Space.xs))
                    Text(L10n.t("cmp.d4.agent.connectable"), style = Type.label.copy(fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp), color = Palette.GreenText)
                }
                Text(L10n.t("cmp.d4.agent.builtinDescV4"), style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp), color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(Space.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalAlignment = Alignment.CenterVertically) {
                    listOf("Cambium MCP", L10n.t("cmp.d4.agent.chipDocs"), L10n.t("cmp.d4.agent.chipGraph")).forEach { tag ->
                        D4Tag(tag, Palette.Inlay)
                    }
                    Spacer(Modifier.weight(1f))
                    if (selected) {
                        IconBox(FluentIcon.CheckmarkCircle, size = 14.dp, tint = Palette.AccentText)
                        Spacer(Modifier.width(Space.xs))
                        Text(L10n.t("cmp.d4.agent.defaultExecutor"), style = Type.label.copy(fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp), color = Palette.AccentText, maxLines = 1)
                    }
                }
            }
        }
        if (!selected) return@D4Card
        Spacer(Modifier.height(Space.sm))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Stroke))
        Spacer(Modifier.height(Space.sm))
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.lg)) {
                DetailMeta(L10n.t("cmp.d4.agent.metaType"), L10n.t("cmp.d4.agent.metaTypeValue"), Modifier.weight(1f))
                DetailMeta(L10n.t("cmp.d4.agent.metaSource"), L10n.t("cmp.d4.agent.metaSourceValue"), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.lg)) {
                DetailMeta(L10n.t("cmp.d4.agent.metaConn"), L10n.t("cmp.d4.agent.metaConnValue"), Modifier.weight(1f))
                DetailMeta(L10n.t("cmp.d4.agent.metaCap"), "Cambium MCP · " + L10n.t("cmp.d4.agent.chipDocs") + " · " + L10n.t("cmp.d4.agent.chipGraph"), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.lg), verticalAlignment = Alignment.CenterVertically) {
                DetailMeta(L10n.t("cmp.d4.agent.metaDist"), L10n.t("cmp.d4.agent.metaDistValue"), Modifier.weight(1f))
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    D4MiniButton(L10n.t("cmp.d4.agent.configModels"), onOpenModelConfig, icon = FluentIcon.Key, height = 24.dp)
                }
            }
        }
        Spacer(Modifier.height(Space.sm))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            BuiltinPermTile(
                Modifier.weight(1f),
                title = L10n.t("cmp.d4.agent.permReadOnly"),
                hint = L10n.t("cmp.d4.agent.permReadOnlyHint"),
                selected = !allowWrites,
                onClick = { pickWrites(false) },
            )
            BuiltinPermTile(
                Modifier.weight(1f),
                title = L10n.t("cmp.d4.agent.permAllow"),
                hint = L10n.t("cmp.d4.agent.permAllowHint"),
                selected = allowWrites,
                onClick = { pickWrites(true) },
            )
        }
        Spacer(Modifier.height(Space.sm))
        Text(L10n.t("cmp.d4.agent.builtinFooter"), style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary)
    }
}

@Composable
private fun DetailMeta(label: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.Top) {
        Text(label, style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp), color = Palette.TextTertiary, modifier = Modifier.width(48.dp))
        Spacer(Modifier.width(Space.sm))
        Text(value, style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp), color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun BuiltinPermTile(modifier: Modifier, title: String, hint: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Radius.controlLg)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 单选瓦片是控件
    Row(
        modifier.d4Edge(D4Edge.CONTROL).height(46.dp).clip(shape)
            .background(if (selected) Palette.Accent.copy(alpha = 0.14f) else if (hovered) Palette.RowSurface else Palette.Inset)
            .border(Material.borderWidth, if (selected) Palette.Accent.copy(alpha = 0.65f) else Palette.Stroke, shape)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioDot(selected = selected)
        Spacer(Modifier.width(Space.sm))
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.label.copy(fontWeight = FontWeight.SemiBold, lineHeight = 15.sp), color = Palette.TextPrimary, maxLines = 1)
            Text(hint, style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AcpAgentCard(
    entry: AgentRackEntry,
    selected: Boolean,
    onSelect: (() -> Unit)?,
) {
    var mode by remember(entry.id) { mutableStateOf(AcpPermissionMode.READ_ONLY) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(entry.id) {
        mode = withContext(Dispatchers.IO) { AcpPermissionMode.fromWire(ConfStore.readKey(permissionKey(entry.id))) }
    }
    val color = when (entry.status) {
        AcpStatus.READY -> Palette.Green
        AcpStatus.NEEDS_AUTH -> Palette.Amber
        else -> Palette.Red
    }
    val ink = when (entry.status) {
        AcpStatus.READY -> Palette.GreenText
        AcpStatus.NEEDS_AUTH -> Palette.AmberText
        else -> Palette.RedText
    }
    val statusText = when (entry.status) {
        AcpStatus.READY -> L10n.t("cmp.d4.agent.connected")
        AcpStatus.NEEDS_AUTH -> L10n.t("cmp.d4.agent.needsAuth")
        else -> L10n.t("cmp.d4.agent.unavailable")
    }
    val desc = buildList {
        entry.source.takeIf { it.isNotBlank() }?.let { add(it) }
        entry.version?.takeIf { it.isNotBlank() }?.let { add("v$it") }
        entry.registryVersion?.takeIf { it.isNotBlank() && it != entry.version }?.let { add(L10n.t("cmp.d4.agent.registryVersion", it)) }
        entry.detail?.takeIf { it.isNotBlank() }?.let { add(it.take(90)) }
    }.joinToString(" · ").ifBlank { entry.description.take(90) }
    D4Card(
        Modifier.fillMaxWidth(),
        onClick = onSelect,
        highlighted = selected,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RadioDot(selected = selected, enabled = entry.selectable)
            Spacer(Modifier.width(Space.sm))
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(Radius.controlLg)).background(color.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) { IconBox(FluentIcon.Bot, size = 16.dp, tint = ink) }
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(entry.name, style = Type.card.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(Space.xs))
                    D4Tag("ACP", Palette.Inlay)
                }
                Text(desc, style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = if (entry.status == AcpStatus.UNAVAILABLE) Palette.RedText else Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(Space.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalAlignment = Alignment.CenterVertically) {
                    D4Tag("session/prompt", Palette.Inlay)
                    D4Tag("permission", Palette.Inlay)
                    if (entry.authMethods.isNotEmpty()) D4Tag(entry.authMethods.first(), Palette.Inlay)
                    Spacer(Modifier.weight(1f))
                }
            }
            Spacer(Modifier.width(Space.sm))
            Column(horizontalAlignment = Alignment.End) {
                D4Tag(statusText, color)
                Spacer(Modifier.height(Space.xs))
                Text(
                    when {
                        selected -> L10n.t("cmp.d4.agent.defaultExecutor")
                        entry.selectable -> L10n.t("cmp.d4.agent.clickToDefault")
                        else -> if (entry.status == AcpStatus.NEEDS_AUTH) L10n.t("cmp.d4.agent.needsAuth") else L10n.t("cmp.d4.agent.unavailable")
                    },
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                    color = if (selected) Palette.AccentText else Palette.TextTertiary,
                    maxLines = 1,
                )
            }
        }
        if (selected && !entry.builtin) {
            Spacer(Modifier.height(Space.sm))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Stroke))
            Spacer(Modifier.height(Space.sm))
            Text(L10n.t("cmp.d4.agent.permission"), style = Type.label.copy(fontWeight = FontWeight.SemiBold, lineHeight = 15.sp), color = Palette.TextSecondary)
            Spacer(Modifier.height(Space.xs))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                AcpPermissionMode.entries.forEach { option ->
                    val labelKey = when (option) {
                        AcpPermissionMode.READ_ONLY -> "cmp.d4.agent.permReadOnly"
                        AcpPermissionMode.ASK -> "cmp.d4.agent.permAsk"
                        AcpPermissionMode.ALLOW_WRITES -> "cmp.d4.agent.permAllow"
                    }
                    val hintKey = when (option) {
                        AcpPermissionMode.READ_ONLY -> "cmp.d4.agent.permReadOnlyHint"
                        AcpPermissionMode.ASK -> "cmp.d4.agent.permAskHint"
                        AcpPermissionMode.ALLOW_WRITES -> "cmp.d4.agent.permAllowHint"
                    }
                    val i = remember { MutableInteractionSource() }
                    val hov by i.collectIsHoveredAsState()
                    val sh = RoundedCornerShape(Radius.controlLg)
                    val on = option == mode
                    Column(
                        Modifier.weight(1f).height(48.dp).d4Edge(D4Edge.CONTROL).clip(sh)
                            .background(if (on) Palette.Accent.copy(alpha = 0.14f) else if (hov) Palette.RowSurface else Palette.Inset)
                            .border(Material.borderWidth, if (on) Palette.Accent.copy(alpha = 0.65f) else Palette.Stroke, sh)
                            .hoverable(i)
                            .clickable(interactionSource = i, indication = null) {
                                mode = option
                                scope.launch(Dispatchers.IO) { ConfStore.writeKey(permissionKey(entry.id), option.wire) }
                            }
                            .padding(horizontal = Space.sm, vertical = Space.xs),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioDot(selected = on, size = 14.dp)
                            Spacer(Modifier.width(Space.xs))
                            Text(L10n.t(labelKey), style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary, maxLines = 1)
                        }
                        Text(L10n.t(hintKey), style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentRegistryView(
    registry: AcpRegistry?,
    detected: List<AcpAgentInfo>,
    query: String,
    onQuery: (String) -> Unit,
    copiedId: String?,
    onCopy: (List<String>) -> Unit,
    onBack: () -> Unit,
    onReload: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = Space.xxl, end = Space.xxl), verticalAlignment = Alignment.CenterVertically) {
            D4MiniButton(L10n.t("cmp.d4.agent.backList"), onBack, icon = FluentIcon.ArrowLeft, height = 28.dp)
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(L10n.t("cmp.d4.agent.registry") + (registry?.let { "（${it.agents.size}）" } ?: ""), style = Type.section.copy(fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold))
                Text(L10n.t("cmp.d4.agent.registryHintV4"), style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            D4MiniButton(L10n.t("toolbar.refresh"), onReload, icon = FluentIcon.ArrowSync, height = 28.dp)
            Spacer(Modifier.width(Space.xs))
            D4MiniButton(L10n.t("cmp.d4.agent.registryOpen"), { browseUrl(ACP_REGISTRY_URL) }, icon = FluentIcon.Open, height = 28.dp)
        }
        Spacer(Modifier.height(Space.sm))
        D4TextField(
            value = query, onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.xxl),
            placeholder = L10n.t("cmp.d4.agent.registrySearch"),
            leading = { IconBox(FluentIcon.Search, size = 14.dp, tint = Palette.TextTertiary) },
        )
        Spacer(Modifier.height(Space.sm))
        val reg = registry
        if (reg == null) {
            Box(Modifier.fillMaxSize().padding(horizontal = Space.xxl)) { D4EmptyNote(L10n.t("cmp.d4.agent.probing")) }
        } else {
            val q = query.trim().lowercase()
            val detectedById = detected.associateBy { it.registryId ?: it.id }
            val entries = reg.agents.filter { a ->
                q.isEmpty() || a.name.lowercase().contains(q) || a.id.lowercase().contains(q) ||
                    a.description.lowercase().contains(q) || a.npx?.packageName?.lowercase()?.contains(q) == true
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = Space.xxl, end = Space.xxl, bottom = Space.xxl),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                entries.forEach { a ->
                    val info = detectedById[a.id]
                    D4Inset(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(a.name, style = Type.label.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 16.sp), color = Palette.TextPrimary, maxLines = 1)
                                Spacer(Modifier.width(Space.xs))
                                D4Tag("v${a.version}", Palette.Inlay)
                                Spacer(Modifier.width(Space.xs))
                                when (info?.status) {
                                    AcpStatus.READY -> D4Tag(L10n.t("cmp.d4.agent.ready"), Palette.Green, dot = true)
                                    AcpStatus.NEEDS_AUTH -> D4Tag(L10n.t("cmp.d4.agent.needsAuth"), Palette.Amber)
                                    AcpStatus.UNAVAILABLE -> D4Tag(L10n.t("cmp.d4.agent.unavailable"), Palette.Red)
                                    null -> D4Tag(L10n.t("cmp.d4.agent.notInstalled"), Palette.Inlay)
                                }
                                Spacer(Modifier.weight(1f))
                                val hints = a.installHints()
                                if (hints.isNotEmpty()) {
                                    D4MiniButton(
                                        if (copiedId == hints.first()) L10n.t("cmp.d4.agent.copied") else L10n.t("cmp.d4.agent.copyInstall"),
                                        { onCopy(hints) },
                                        icon = FluentIcon.Copy,
                                        height = 24.dp,
                                    )
                                }
                            }
                            Text("${a.id} · ${a.description}", style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val hints = a.installHints()
                            Text(
                                listOfNotNull(
                                    hints.joinToString("   ·   ").takeIf { it.isNotBlank() },
                                    info?.source?.takeIf { it.isNotBlank() },
                                    info?.version?.takeIf { it.isNotBlank() }?.let { "v$it" },
                                ).joinToString(" · "),
                                style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp),
                                color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (entries.isEmpty()) D4EmptyNote("没有匹配「$query」的 Agent")
            }
        }
    }
}

@Composable
private fun AgentModelConfigView(model: AppModel, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = Space.xxl, end = Space.xxl), verticalAlignment = Alignment.CenterVertically) {
            D4MiniButton(L10n.t("cmp.d4.agent.backList"), onBack, icon = FluentIcon.ArrowLeft, height = 28.dp)
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(L10n.t("cmp.d4.agent.configModels"), style = Type.section.copy(fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold))
                Text(L10n.t("cmp.d4.agent.configModelsSub"), style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(Space.sm))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = Space.xxl, end = Space.xxl, top = Space.sm, bottom = Space.xxl)) {
            AiSettingsPane(model, showLegacyAgentCard = false)
        }
    }
}

// ══════════════════ 外观 ══════════════════

@Composable
private fun AppearancePrefsPane() {
    val current = Skins.current.id
    var message by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = Space.xxl, end = Space.xxl, bottom = Space.xxl)) {
        Text(L10n.t("cmp.d4.appearance.title"), style = Type.title.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold))
        Spacer(Modifier.height(2.dp))
        Text(L10n.t("cmp.d4.appearance.hintV4"), style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextSecondary)
        Spacer(Modifier.height(Space.md))
        message?.let {
            D4Inset(Modifier.fillMaxWidth()) {
                IconBox(FluentIcon.Warning, size = 14.dp, tint = Palette.AmberText)
                Spacer(Modifier.width(Space.xs))
                Text(it, style = Type.label, color = Palette.AmberText)
            }
            Spacer(Modifier.height(Space.sm))
        }
        Skins.all.chunked(4).forEach { rowSkins ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                rowSkins.forEach { skin ->
                    ThemeMaterialCard(
                        skin = skin,
                        selected = skin.id == current,
                        modifier = Modifier.weight(1f),
                        onClick = { message = Skins.select(skin.id) },
                    )
                }
                repeat(4 - rowSkins.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(Space.sm))
        }
        Spacer(Modifier.height(Space.xs))
        Text(L10n.t("cmp.d4.appearance.footerV4"), style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary)
    }
}

@Composable
private fun ThemeMaterialCard(skin: Skin, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val lift = animateFloatAsState(if (hovered && !Motion.reducedMotion) 1f else 0f, canopy.ui.quickTween(), label = "themeCardLift")
    val previewShape = RoundedCornerShape(Radius.controlLg)
    // 材质卡是单选控件（缩略图 + 标签）
    Column(
        modifier
            .d4Edge(D4Edge.CONTROL)
            .graphicsLayer {
                val s = 1f + 0.02f * lift.value
                scaleX = s; scaleY = s
            }
            .clip(RoundedCornerShape(Radius.controlLg))
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.RadioButton
                this.selected = selected
            },
    ) {
        Box(
            Modifier.fillMaxWidth().height(64.dp).clip(previewShape)
                .border(
                    if (selected) 2.dp else Material.borderWidth,
                    when {
                        selected -> Palette.Accent
                        hovered -> Palette.StrokeHover
                        else -> Palette.Stroke
                    },
                    previewShape,
                ),
        ) {
            ThemePreview(skin, Modifier.matchParentSize().padding(2.dp).clip(previewShape))
        }
        Spacer(Modifier.height(Space.xs))
        Text(
            if (L10n.language == AppLanguage.ZH_CN || L10n.language == AppLanguage.ZH_TW) skin.titleZh else skin.titleEn,
            style = Type.label.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
            color = if (selected) Palette.TextPrimary else Palette.TextSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

// ══════════════════ 通用 ══════════════════

@Composable
private fun GeneralPrefsPane(model: AppModel) {
    val language = L10n.language
    var langMessage by remember { mutableStateOf<String?>(null) }
    var motionMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = Space.xxl, end = Space.xxl, bottom = Space.xxl), verticalArrangement = Arrangement.spacedBy(Space.md)) {
        Column {
            Text(L10n.t("settings.general"), style = Type.title.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold))
            Spacer(Modifier.height(2.dp))
            Text(L10n.t("cmp.d4.general.sub"), style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextSecondary)
        }
        D4Card(Modifier.fillMaxWidth()) {
            Text(L10n.t("settings.language"), style = Type.section.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold))
            Spacer(Modifier.height(Space.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                AppLanguage.entries.forEach { lang ->
                    D4MiniButton(
                        lang.label,
                        onClick = {
                            val err = L10n.setLanguage(lang)
                            langMessage = err?.let { L10n.t("cmp.settings.languageWriteFailed", it) }
                        },
                        primary = lang == language,
                        height = 28.dp,
                    )
                }
            }
            langMessage?.let {
                Spacer(Modifier.height(Space.sm))
                Text(it, style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.AmberText)
            }
        }
        D4Card(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(L10n.t("cmp.settings.reducedMotion"), style = Type.section.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold))
                    Text(L10n.t("cmp.settings.reducedMotionHint"), style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextSecondary)
                }
                Switch(
                    checked = Motion.reducedMotion,
                    colors = fluentSwitchColors(),
                    onCheckedChange = { enabled ->
                        Motion.reducedMotion = enabled
                        scope.launch(Dispatchers.IO) {
                            val err = ConfStore.writeKey("app.reducedMotion", enabled.toString())
                            if (err != null) motionMessage = L10n.t("cmp.settings.writeFailed", err)
                        }
                    },
                )
            }
            motionMessage?.let {
                Spacer(Modifier.height(Space.sm))
                Text(it, style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.AmberText)
            }
        }
        AutostartCardV4()
        SchedulePane(model)
        D4Card(Modifier.fillMaxWidth()) {
            Text("Cambium 引擎", style = Type.section.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold))
            Spacer(Modifier.height(Space.xs))
            Text(
                L10n.t("cmp.d4.general.engineNote"),
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextSecondary,
            )
        }
    }
}

@Composable
private fun AutostartCardV4() {
    val dir = remember { SysInt.autostartDir() }
    val probe by produceState<Pair<String?, Boolean>?>(initialValue = null) {
        value = withContext(Dispatchers.IO) {
            autostartEntry() to (File(dir, "canopy.desktop").isFile)
        }
    }
    val entry = probe?.first
    var enabled by remember { mutableStateOf(false) }
    LaunchedEffect(probe) { probe?.let { enabled = it.second } }
    var message by remember { mutableStateOf<String?>(null) }
    D4Card(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(L10n.t("cmp.settings.autostartShort"), style = Type.section.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold))
                Spacer(Modifier.height(2.dp))
                Text(
                    when {
                        probe == null -> L10n.t("cmp.settings.loading")
                        entry != null -> L10n.t("cmp.settings.entryPath", entry)
                        else -> L10n.t("cmp.settings.autostartDevNote")
                    },
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextSecondary,
                )
            }
            Switch(
                checked = enabled && entry != null,
                colors = fluentSwitchColors(),
                enabled = entry != null,
                onCheckedChange = { on ->
                    val e = entry
                    if (e == null) {
                        message = L10n.t("cmp.settings.autostartNoEntry")
                        return@Switch
                    }
                    val err = SysInt.setAutostart(dir, e, on)
                    if (err == null) {
                        enabled = on
                        message = if (on) L10n.t("cmp.settings.autostartWritten", dir.absolutePath)
                        else L10n.t("cmp.settings.autostartRemoved")
                    } else message = err
                },
            )
        }
        message?.let {
            Spacer(Modifier.height(Space.sm))
            Text(it, style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextSecondary)
        }
    }
}

// ══════════════════ 开源感谢 ══════════════════

private data class CreditEntry(val title: String, val license: String)

@Composable
private fun creditEntries(): List<CreditEntry> = listOf(
    CreditEntry("Kotlin Standard Library", "Apache License 2.0 · JetBrains"),
    CreditEntry("Compose Multiplatform", "Apache License 2.0 · Desktop / Foundation / Material3 / UI"),
    CreditEntry("Skiko (Skia for Kotlin)", "Apache License 2.0 · " + L10n.t("cmp.d4.credits.skia")),
    CreditEntry("Koog", "Apache License 2.0 · " + L10n.t("cmp.d4.credits.koog")),
    CreditEntry("kotlinx.coroutines · serialization", "Apache License 2.0 · " + L10n.t("cmp.d4.credits.kotlinx")),
    CreditEntry("Ktor · OkHttp", "Apache License 2.0 · " + L10n.t("cmp.d4.credits.http")),
    CreditEntry("Compose WebView · KCEF", "Apache 2.0 / LGPL-2.1 / BSD-3-Clause · " + L10n.t("cmp.d4.credits.webview")),
    CreditEntry("OpenCodeReview", "Apache License 2.0 · " + L10n.t("cmp.d4.credits.ocr")),
    CreditEntry("Fluent System Icons", "MIT License · " + L10n.t("cmp.d4.credits.icons")),
    CreditEntry("Cambium / Dendro", L10n.t("cmp.d4.credits.engine")),
)

@Composable
private fun CreditsPrefsPane() {
    var showLicense by remember { mutableStateOf(false) }
    if (showLicense) {
        Column(Modifier.fillMaxSize().padding(start = Space.xxl, end = Space.xxl, bottom = Space.xxl)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                D4MiniButton(L10n.t("cmp.d4.credits.back"), { showLicense = false }, icon = FluentIcon.ArrowLeft, height = 28.dp)
                Spacer(Modifier.width(Space.sm))
                Text(L10n.t("cmp.d4.credits.fullTitle"), style = Type.title.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold))
            }
            Spacer(Modifier.height(Space.sm))
            D4Card(Modifier.fillMaxWidth().weight(1f)) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    MarkdownText(L10n.doc(DocKind.OPEN_SOURCE), Modifier.fillMaxWidth(), style = Type.body)
                }
            }
        }
        return
    }
    val entries = creditEntries()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = Space.xxl, end = Space.xxl, bottom = Space.xxl)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(L10n.t("settings.openSource"), style = Type.title.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold))
                Spacer(Modifier.height(2.dp))
                Text(L10n.t("cmp.d4.credits.subV4"), style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextSecondary)
            }
            Spacer(Modifier.width(Space.sm))
            D4PillButton(L10n.t("cmp.d4.credits.viewFull"), { showLicense = true }, icon = FluentIcon.DocumentText)
        }
        Spacer(Modifier.height(Space.md))
        entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                pair.forEach { entry ->
                    // 两行文字 34 + 外框留白 24×2 + 描边 2 = 84
                    D4Card(
                        Modifier.weight(1f).height(84.dp),
                        onClick = { showLicense = true },
                    ) {
                        Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(26.dp).clip(RoundedCornerShape(Radius.tile)).background(Palette.Accent.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) { IconBox(FluentIcon.DocumentText, size = 14.dp, tint = Palette.AccentText) }
                            Spacer(Modifier.width(Space.sm))
                            Column(Modifier.weight(1f)) {
                                Text(entry.title, style = Type.label.copy(fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 15.sp), color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(entry.license, style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp), color = Palette.TextTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.width(Space.xs))
                            D4Tag(L10n.t("cmp.d4.credits.licenseTag"), Palette.Accent)
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(Space.sm))
        }
        Spacer(Modifier.height(Space.xs))
        Text(L10n.t("cmp.d4.credits.footer"), style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
