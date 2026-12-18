// DesktopV4Prefs.kt —— 原生风格的偏好设置窗口（窗口内模态，不占主导航；侧栏没有设置入口）。
//
// 【四个分类】Agent 与执行 / 外观 / 通用 / 开源感谢。
// · Agent 与执行：只有一个 Agent 列表——内置默认 Canopy Agent 永远第一，其后是本机 ACP 探测结果；
//   不再出现「自动 / 内置 / 系统」下拉或框架名。旧 ai.* 键迁移到 agent.default。内置 Agent 需要的
//   provider / API Key 配置复用 AiSettingsPane（隐藏旧系统 Agent 卡，API Key 仍只进平台安全存储）。
// · 外观：14 套主题材质卡片，点击即 Skins.select 全量换令牌（色板 / 圆角 / 阴影 / 光泽 / 材质）。
// · 通用：四语言、减少动效、自启动（与旧设置页共享同一 conf 键与平台实现）。
// · 开源感谢：L10n.doc(OPEN_SOURCE) 原生 Markdown 渲染（Koog 只在这里做许可证归属，不进 Agent 列表）。

package canopy.ui.desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.unit.dp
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
import canopy.ui.SchedulePane
import canopy.ui.Palette
import canopy.ui.Radius
import canopy.ui.Skin
import canopy.ui.Skins
import canopy.ui.Space
import canopy.ui.Type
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
    var tab by remember(initialTab) { mutableStateOf(initialTab) }
    val focus = remember { FocusRequester() }
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        if (Motion.reducedMotion) appear.snapTo(1f) else appear.animateTo(1f, tween(Motion.duration(260), easing = Motion.easeOut))
    }
    val scrimInteraction = remember { MutableInteractionSource() }
    Box(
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
        // 遮罩（点击关闭）在面板之下；面板自己吞掉点击，避免穿透到遮罩。
        Box(
            Modifier.fillMaxSize().background(Palette.Scrim)
                .clickable(interactionSource = scrimInteraction, indication = null, onClick = onDismiss),
        )
        val shape = RoundedCornerShape(Radius.card)
        Row(
            Modifier
                .align(Alignment.Center)
                .fillMaxWidth(0.86f)
                .fillMaxHeight(0.88f)
                .graphicsLayer {
                    alpha = appear.value
                    val s = 0.96f + 0.04f * appear.value
                    scaleX = s; scaleY = s
                }
                .pointerInput(Unit) { detectTapGestures { } }
                .skinShadow(Radius.card)
                .clip(shape)
                .background(Palette.Popover)
                .skinGloss(Radius.card)
                .border(Material.borderWidth, Palette.StrokeHover, shape),
        ) {
            // ── 左侧分类栏 ──
            Column(
                Modifier.width(DesktopDims.PrefsRail.dp).fillMaxHeight().background(Palette.Sidebar)
                    .padding(horizontal = Space.md, vertical = Space.lg),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(32.dp).clip(RoundedCornerShape(Radius.control)).background(Palette.Accent.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) { IconBox(FluentIcon.Settings, size = 18.dp, tint = Palette.AccentText) }
                    Spacer(Modifier.width(Space.sm))
                    Column(Modifier.weight(1f)) {
                        Text(L10n.t("cmp.d4.prefs.title"), style = Type.card.copy(fontWeight = FontWeight.SemiBold))
                        Text("Canopy", style = Type.micro, color = Palette.TextTertiary)
                    }
                }
                Spacer(Modifier.height(Space.md))
                PrefsTab.entries.forEach { item ->
                    PrefsTabItem(item, selected = tab == item, onClick = { tab = item })
                }
                Spacer(Modifier.weight(1f))
                Text("Sylva · Cambium", style = Type.micro, color = Palette.TextTertiary)
            }
            // ── 右侧内容 ──
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(L10n.t(tab.titleKey), style = Type.title, modifier = Modifier.weight(1f))
                    D4ToolButton(FluentIcon.Dismiss, onClick = onDismiss, description = L10n.t("common.close"))
                }
                ThemeAccentBar(Modifier.padding(horizontal = Space.lg))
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

@Composable
private fun PrefsTabItem(tab: PrefsTab, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(Radius.control)
    val bg = when {
        selected -> Palette.Accent.copy(alpha = 0.18f)
        hovered -> Palette.CardHover
        else -> androidx.compose.ui.graphics.Color.Transparent
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                this.selected = selected
            }
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = Space.md, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBox(tab.icon, size = 18.dp, tint = if (selected) Palette.AccentText else Palette.TextSecondary)
        Spacer(Modifier.width(Space.sm))
        Text(
            L10n.t(tab.titleKey),
            style = Type.body.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) Palette.TextPrimary else Palette.TextSecondary,
        )
    }
}

private fun browse(url: String) = browseUrl(url)

// ══════════════════ Agent 与执行 ══════════════════

@Composable
private fun AgentPrefsPane(model: AppModel) {
    var detected by remember { mutableStateOf<List<AcpAgentInfo>?>(null) }
    var registry by remember { mutableStateOf<AcpRegistry?>(null) }
    var selectedId by remember { mutableStateOf(BUILTIN_AGENT_ID) }
    var reloadTick by remember { mutableStateOf(0) }
    var showRegistry by remember { mutableStateOf(false) }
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
    val selectedAcsInfo = detected?.firstOrNull { it.id == selected.id }
    val selectedDetected = detected.orEmpty()
    val readyCount = selectedDetected.count { it.status == AcpStatus.READY }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.xl), verticalArrangement = Arrangement.spacedBy(Space.md)) {
        Text(L10n.t("cmp.d4.agent.defaultLabel"), style = Type.section)
        MarkdownText(L10n.t("cmp.d4.agent.acpNote"), style = Type.micro.copy(color = Palette.TextSecondary))
        Spacer(Modifier.height(Space.xs))

        // 第一项永远是内置默认（不显示框架名）。
        AgentEntryCard(
            entry = rack.first(),
            selected = selected.id == BUILTIN_AGENT_ID,
            onSelect = {
                selectedId = BUILTIN_AGENT_ID
                scope.launch(Dispatchers.IO) { ConfStore.writeKey("agent.default", BUILTIN_AGENT_ID) }
            },
        )

        Spacer(Modifier.height(Space.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(L10n.t("cmp.d4.agent.acpDetected"), style = Type.section, modifier = Modifier.weight(1f))
            if (detected == null) {
                D4LiveDot(Palette.Accent, size = 6.dp)
                Spacer(Modifier.width(Space.xs))
                Text(L10n.t("cmp.d4.agent.probing"), style = Type.micro, color = Palette.TextSecondary)
            } else {
                Text("${L10n.t("cmp.d4.agent.ready")} $readyCount / ${detected!!.size}", style = Type.label, color = Palette.TextTertiary)
                Spacer(Modifier.width(Space.sm))
                D4ToolButton(FluentIcon.ArrowSync, onClick = {
                    detected = null
                    reloadTick++
                }, enabled = true, description = L10n.t("toolbar.refresh"))
            }
        }
        when {
            detected == null -> D4EmptyNote(L10n.t("cmp.d4.agent.probing"))
            detected!!.isEmpty() -> D4EmptyNote(L10n.t("cmp.d4.agent.none"))
            else -> rack.drop(1).forEach { entry ->
                AgentEntryCard(
                    entry = entry,
                    selected = selected.id == entry.id,
                    onSelect = if (entry.selectable) {
                        {
                            selectedId = entry.id
                            scope.launch(Dispatchers.IO) { ConfStore.writeKey("agent.default", entry.id) }
                        }
                    } else null,
                )
            }
        }

        // ── ACP 注册表目录（46 条；只展示安装方式与检测状态，不自动安装/下载）──
        D4Card(Modifier.fillMaxWidth(), padding = PaddingValues(Space.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBox(FluentIcon.Globe, size = 18.dp, tint = Palette.AccentText)
                Spacer(Modifier.width(Space.sm))
                Column(Modifier.weight(1f)) {
                    Text(
                        L10n.t("cmp.d4.agent.registry") + (registry?.let { "（${it.agents.size}）" } ?: ""),
                        style = Type.section,
                    )
                }
                D4MiniButton(L10n.t("cmp.d4.agent.registryOpen"), { browse(ACP_REGISTRY_URL) }, icon = FluentIcon.Open)
                Spacer(Modifier.width(Space.xs))
                D4MiniButton(
                    if (showRegistry) L10n.t("common.close") else L10n.t("cmp.d4.agent.registry"),
                    { showRegistry = !showRegistry },
                    icon = if (showRegistry) FluentIcon.ChevronUp else FluentIcon.ChevronDown,
                )
            }
            Spacer(Modifier.height(Space.sm))
            Text(L10n.t("cmp.d4.agent.registryHint"), style = Type.label, color = Palette.TextSecondary)
            if (showRegistry) {
                val reg = registry
                if (reg == null) {
                    Spacer(Modifier.height(Space.sm))
                    D4EmptyNote(L10n.t("cmp.d4.agent.probing"))
                } else {
                    Spacer(Modifier.height(Space.sm))
                    D4TextField(
                        value = registryQuery,
                        onValueChange = { registryQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = L10n.t("cmp.d4.agent.registrySearch"),
                    )
                    Spacer(Modifier.height(Space.sm))
                    val q = registryQuery.trim().lowercase()
                    val detectedById = selectedDetected.associateBy { it.registryId ?: it.id }
                    val entries = reg.agents.filter { a ->
                        q.isEmpty() || a.name.lowercase().contains(q) || a.id.lowercase().contains(q) ||
                            a.description.lowercase().contains(q) || a.npx?.packageName?.lowercase()?.contains(q) == true
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                        entries.forEach { a ->
                            val info = detectedById[a.id]
                            val status = info?.status
                            D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.sm, vertical = Space.sm)) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(a.name, style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                                        Spacer(Modifier.width(Space.xs))
                                        D4Tag("v${a.version}", Palette.Inlay)
                                        Spacer(Modifier.width(Space.xs))
                                        when (status) {
                                            AcpStatus.READY -> D4Tag(L10n.t("cmp.d4.agent.ready"), Palette.Green, dot = true)
                                            AcpStatus.NEEDS_AUTH -> D4Tag(L10n.t("cmp.d4.agent.needsAuth"), Palette.Amber)
                                            AcpStatus.UNAVAILABLE -> D4Tag(L10n.t("cmp.d4.agent.unavailable"), Palette.Red)
                                            else -> D4Tag(L10n.t("cmp.d4.agent.notInstalled"), Palette.Inlay)
                                        }
                                    }
                                    Text("${a.id} · ${a.description}", style = Type.micro, color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val hints = a.installHints()
                                    if (hints.isNotEmpty()) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                hints.joinToString("   ·   "),
                                                style = Type.micro, color = Palette.TextTertiary,
                                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Spacer(Modifier.width(Space.xs))
                                            D4MiniButton(
                                                if (copiedId == a.id) L10n.t("cmp.d4.agent.copied") else L10n.t("cmp.d4.agent.copyInstall"),
                                                onClick = {
                                                    if (copyText(hints.first())) copiedId = a.id
                                                },
                                                icon = FluentIcon.Copy,
                                            )
                                        }
                                    }
                                    if (info != null) {
                                        val own = listOfNotNull(
                                            info.source.takeIf { it.isNotBlank() },
                                            info.version.takeIf { it.isNotBlank() }?.let { "本机 $it" },
                                            info.detail.takeIf { it.isNotBlank() },
                                        ).joinToString(" · ")
                                        if (own.isNotBlank()) {
                                            Text(own, style = Type.micro, color = if (status == AcpStatus.UNAVAILABLE) Palette.RedText else Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                        if (entries.isEmpty()) {
                            D4EmptyNote("注册表里没有匹配「$registryQuery」的 Agent")
                        }
                    }
                }
            }
        }

        // 选中项的具体配置：内置 → AI provider/Key 配置；ACP → 权限策略。
        if (selected.builtin) {
            Spacer(Modifier.height(Space.xs))
            Text(selected.descriptionKey?.let { L10n.t(it) } ?: selected.description, style = Type.label, color = Palette.TextSecondary)
            // 复用既有 AI 配置（provider / 模型 / 安全存储 API Key / 连通性测试）——
            // 隐藏旧的「系统 Agent / 后端模式」卡，避免与新单列表重复。
            AiSettingsPane(model, showLegacyAgentCard = false)
        } else {
            PermissionCard(selected, selectedAcsInfo)
        }
    }
}

@Composable
private fun AgentEntryCard(
    entry: AgentRackEntry,
    selected: Boolean,
    onSelect: (() -> Unit)?,
) {
    val shape = RoundedCornerShape(Radius.card)
    val modifier = Modifier.fillMaxWidth().then(
        if (selected) Modifier.border(Material.borderWidth.coerceAtLeast(2.dp), Palette.Accent.copy(alpha = 0.85f), shape) else Modifier
    )
    D4Card(
        modifier = modifier,
        onClick = onSelect,
        padding = PaddingValues(Space.md),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(Radius.control))
                    .background(if (entry.builtin) Palette.Accent.copy(alpha = 0.18f) else Palette.Inlay),
                contentAlignment = Alignment.Center,
            ) {
                IconBox(if (entry.builtin) FluentIcon.Sparkle else FluentIcon.Bot, size = 20.dp, tint = if (entry.builtin) Palette.AccentText else Palette.AiText)
            }
            Spacer(Modifier.width(Space.md))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(entry.name, style = Type.card.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(Space.sm))
                    when {
                        entry.builtin -> D4Tag(L10n.t("cmp.d4.agent.defaultTag"), Palette.Accent)
                        entry.status == AcpStatus.READY -> D4Tag(L10n.t("cmp.d4.agent.ready"), Palette.Green, dot = true)
                        entry.status == AcpStatus.NEEDS_AUTH -> D4Tag(L10n.t("cmp.d4.agent.needsAuth"), Palette.Amber)
                        else -> D4Tag(L10n.t("cmp.d4.agent.unavailable"), Palette.Red)
                    }
                    if (!entry.builtin) {
                        Spacer(Modifier.width(Space.xs))
                        D4Tag("ACP", Palette.Inlay)
                    }
                }
                val desc = if (entry.builtin) (entry.descriptionKey?.let { L10n.t(it) } ?: entry.description) else entry.description
                Text(desc, style = Type.label, color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (selected) {
                IconBox(FluentIcon.CheckmarkCircle, size = 20.dp, tint = Palette.AccentText)
            }
        }
        if (!entry.builtin) {
            val meta = listOfNotNull(
                entry.source.takeIf { it.isNotBlank() },
                entry.version?.let { "v$it" },
                entry.registryVersion?.takeIf { it.isNotBlank() && it != entry.version }?.let { "注册表 v$it" },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(meta, style = Type.micro, color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!entry.detail.isNullOrBlank()) {
                Text(
                    entry.detail,
                    style = Type.micro,
                    color = when (entry.status) {
                        AcpStatus.UNAVAILABLE -> Palette.RedText
                        AcpStatus.NEEDS_AUTH -> Palette.AmberText
                        else -> Palette.TextSecondary
                    },
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PermissionCard(entry: AgentRackEntry, info: AcpAgentInfo?) {
    var mode by remember(entry.id) { mutableStateOf(AcpPermissionMode.READ_ONLY) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(entry.id) {
        mode = withContext(Dispatchers.IO) { AcpPermissionMode.fromWire(ConfStore.readKey(permissionKey(entry.id))) }
    }
    D4Card(Modifier.fillMaxWidth(), padding = PaddingValues(Space.md)) {
        Text(L10n.t("cmp.d4.agent.permission"), style = Type.section)
        Spacer(Modifier.height(Space.xs))
        if (info != null) {
            val line = listOfNotNull(
                info.source.takeIf { it.isNotBlank() },
                info.version.takeIf { it.isNotBlank() }?.let { "v$it" },
                info.executablePath?.takeIf { it.isNotBlank() },
                info.launchArgs.takeIf { it.isNotEmpty() }?.joinToString(" "),
            ).joinToString(" · ")
            if (line.isNotBlank()) {
                Text(line, style = Type.micro, color = Palette.TextTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(Space.sm))
            }
        }
        PermissionChoices(mode) { next ->
            mode = next
            scope.launch(Dispatchers.IO) { ConfStore.writeKey(permissionKey(entry.id), next.wire) }
        }
        if (entry.status == AcpStatus.NEEDS_AUTH) {
            Spacer(Modifier.height(Space.sm))
            Text(L10n.t("cmp.d4.agent.needsAuth") + "：${entry.detail.orEmpty()}", style = Type.micro, color = Palette.AmberText)
        }
    }
}

@Composable
private fun PermissionChoices(mode: AcpPermissionMode, onPick: (AcpPermissionMode) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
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
            val interaction = remember(option) { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val selected = option == mode
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.control))
                    .background(if (selected) Palette.Accent.copy(alpha = 0.16f) else if (hovered) Palette.CardHover else Palette.Inlay)
                    .hoverable(interaction)
                    .clickable(interactionSource = interaction, indication = null) { onPick(option) }
                    .padding(horizontal = Space.md, vertical = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBox(if (selected) FluentIcon.CheckboxChecked else FluentIcon.CheckboxUnchecked, size = 18.dp, tint = if (selected) Palette.AccentText else Palette.TextTertiary)
                Spacer(Modifier.width(Space.sm))
                Column(Modifier.weight(1f)) {
                    Text(L10n.t(labelKey), style = Type.card, color = Palette.TextPrimary)
                    Text(L10n.t(hintKey), style = Type.micro, color = Palette.TextSecondary)
                }
            }
        }
    }
}

// ══════════════════ 外观 ══════════════════

@Composable
private fun AppearancePrefsPane() {
    val current = Skins.current.id
    var message by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.xl), verticalArrangement = Arrangement.spacedBy(Space.md)) {
        Text(L10n.t("cmp.d4.appearance.title"), style = Type.section)
        Text(L10n.t("cmp.d4.appearance.hint"), style = Type.label, color = Palette.TextSecondary)
        message?.let {
            D4Inset(Modifier.fillMaxWidth()) {
                IconBox(FluentIcon.Warning, size = 16.dp, tint = Palette.AmberText)
                Spacer(Modifier.width(Space.xs))
                Text(it, style = Type.micro, color = Palette.AmberText)
            }
        }
        Skins.all.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                pair.forEach { skin ->
                    ThemeMaterialCard(
                        skin = skin,
                        selected = skin.id == current,
                        modifier = Modifier.weight(1f),
                        onClick = { message = Skins.select(skin.id) },
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ThemeMaterialCard(skin: Skin, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(skin.radiusCard)
    Box(
        modifier.then(
            if (selected) Modifier.border(Material.borderWidth.coerceAtLeast(2.dp), Palette.Accent, RoundedCornerShape(Radius.card)) else Modifier
        ),
    ) {
        D4Card(modifier = Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(Space.md)) {
            // 迷你界面缩略：底 / 侧栏 / 卡 / 强调色全部来自该皮肤的真实字段，不手写色值。
            Row(
                Modifier.fillMaxWidth().height(64.dp).clip(shape).background(skin.bgBase).border(1.dp, skin.strokeHover, shape),
            ) {
                Box(Modifier.width(28.dp).fillMaxHeight().background(skin.sidebar))
                Column(Modifier.weight(1f).padding(Space.sm), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        listOf(skin.card, skin.cardHover, skin.cardPressed).forEach { c ->
                            Box(Modifier.weight(1f).height(24.dp).clip(RoundedCornerShape(skin.radiusControl)).background(c))
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(16.dp).clip(RoundedCornerShape(999.dp)).background(skin.accent))
                        Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(999.dp)).background(skin.accentAlt))
                        Box(Modifier.weight(0.6f).height(4.dp).clip(RoundedCornerShape(999.dp)).background(skin.textSecondary))
                    }
                }
            }
            Spacer(Modifier.height(Space.sm))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (L10n.language == AppLanguage.EN) skin.titleEn else skin.titleZh,
                        style = Type.card.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${skin.titleEn} · R${skin.radiusCard.value.toInt()} · ${skin.shadow.name.lowercase()}${if (skin.gloss) " · gloss" else ""}",
                        style = Type.micro, color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (selected) D4Tag(L10n.t("cmp.d4.appearance.current"), Palette.Accent)
            }
        }
    }
}

// ══════════════════ 通用 ══════════════════

@Composable
private fun GeneralPrefsPane(model: AppModel) {
    val language = L10n.language
    var langMessage by remember { mutableStateOf<String?>(null) }
    var motionMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.xl), verticalArrangement = Arrangement.spacedBy(Space.md)) {
        // 语言
        D4Card(Modifier.fillMaxWidth()) {
            Text(L10n.t("settings.language"), style = Type.section)
            Spacer(Modifier.height(Space.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                AppLanguage.entries.forEach { lang ->
                    D4MiniButton(
                        lang.label,
                        onClick = {
                            val err = L10n.setLanguage(lang)
                            langMessage = err?.let { L10n.t("cmp.settings.languageWriteFailed", it) }
                        },
                        container = if (lang == language) Palette.Accent else Palette.Inlay,
                        onContainer = if (lang == language) Palette.OnAccent else Palette.TextSecondary,
                    )
                }
            }
            langMessage?.let {
                Spacer(Modifier.height(Space.sm))
                Text(it, style = Type.micro, color = Palette.AmberText)
            }
        }
        // 减少动效
        D4Card(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(L10n.t("cmp.settings.reducedMotion"), style = Type.section)
                    Text(L10n.t("cmp.settings.reducedMotionHint"), style = Type.micro, color = Palette.TextSecondary)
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
                Text(it, style = Type.micro, color = Palette.AmberText)
            }
        }
        AutostartCardV4()
        // 定时浅/深更新（复用旧设置里的 SchedulePane：同一 AutoUpdateSettings / 定时器接线）。
        SchedulePane(model)
        // 引擎 / 数据说明
        D4Card(Modifier.fillMaxWidth()) {
            Text("Cambium 引擎", style = Type.section)
            Spacer(Modifier.height(Space.xs))
            Text(
                "所有仓库状态、文档与进度写入都经引擎子进程完成；客户端只写配置与自启动条目。AI 密钥只进平台安全存储。",
                style = Type.label, color = Palette.TextSecondary,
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
                Text(L10n.t("cmp.settings.autostartShort"), style = Type.section)
                Spacer(Modifier.height(Space.xs))
                Text(
                    when {
                        probe == null -> L10n.t("cmp.settings.loading")
                        entry != null -> L10n.t("cmp.settings.entryPath", entry)
                        else -> L10n.t("cmp.settings.autostartDevNote")
                    },
                    style = Type.micro, color = Palette.TextSecondary,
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
            Text(it, style = Type.micro, color = Palette.TextSecondary)
        }
    }
}

// ══════════════════ 开源感谢 ══════════════════

@Composable
private fun CreditsPrefsPane() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.xl), verticalArrangement = Arrangement.spacedBy(Space.md)) {
        Text(L10n.t("cmp.d4.credits.sub"), style = Type.section)
        D4Card(Modifier.fillMaxWidth()) {
            MarkdownText(L10n.doc(DocKind.OPEN_SOURCE), Modifier.fillMaxWidth(), style = Type.body)
        }
    }
}
