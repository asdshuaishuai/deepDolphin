// AiViews.kt —— C7 AI 设置页 + C6 AI 助手对话页。
//
// 【key 纪律】key 只进 libsecret（secret-tool 子进程，0600 兜底文件批 4 补）；
// 不进 conf、不进日志。【诚实】未配置给原因与下一步；工具循环事件可见。

package canopy.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import canopy.ai.*
import canopy.agent.SystemAgent
import canopy.agent.SystemAgentDiscovery
import canopy.agent.discoverSystemAgents
import canopy.engine.EngineLocator
import canopy.sysint.LEGACY_AUTOSTART_FILE
import canopy.sysint.SysInt
import canopy.sysint.migratedDir
import canopy.ui.Palette
import canopy.ui.Radius
import canopy.ui.Space
import canopy.ui.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.foundation.layout.PaddingValues

/** key 的安全存储读写（libsecret secret-tool；失败如实告知）。 */
object SecretStore {
    /** 目录渠道按 provider 隔离；自定义端点再按规范化 URL 哈希隔离，避免同渠道不同服务共用 key。 */
    fun keyIdentity(providerID: String, baseURL: String, customEndpoint: Boolean): String {
        val provider = providerID.ifBlank { "custom" }
        if (!customEndpoint || baseURL.isBlank()) return provider
        val normalized = baseURL.trim().trimEnd('/')
        val hash = java.security.MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(Charsets.UTF_8))
            .take(8)
            .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        return "$provider@$hash"
    }

    fun keyIdentity(settings: AiSettings): String =
        keyIdentity(settings.providerID, settings.baseURL, settings.customEndpoint)

    private fun keyFile(providerID: String): File {
        val suffix = providerID.map { if (it.isLetterOrDigit() || it in "-_.") it else '_' }.joinToString("")
        return File(ConfStore.dir(), if (suffix.isBlank()) "ai.key" else "ai-$suffix.key")
    }

    private fun secretLookup(attrs: List<String>): Pair<Int, String>? = try {
        val proc = ProcessBuilder(listOf("secret-tool", "lookup") + attrs).start()
        val out = proc.inputStream.bufferedReader(Charsets.UTF_8).readText()
        proc.errorStream.bufferedReader(Charsets.UTF_8).readText()
        Pair(proc.waitFor(), out.trim())
    } catch (_: java.io.IOException) {
        null
    }

    private fun attrs(providerID: String): List<String> = listOf(
        "application", "canopy", "service", "canopy-ai", "username", "api-key:$providerID",
    )
    private val legacyAttrs = listOf("application", "canopy", "service", "canopy-ai", "username", "api-key")
    private val oldBrandAttrs = listOf("application", "deepdolphin", "service", "deepdolphin-ai", "username", "api-key")

    private fun secretLookupForProvider(providerID: String): Pair<Int, String>? =
        secretLookup(attrs(providerID))?.takeIf { it.first == 0 && it.second.isNotBlank() }

    private fun legacySecret(): String? =
        listOf(legacyAttrs, oldBrandAttrs).firstNotNullOfOrNull { attrs ->
            secretLookup(attrs)?.takeIf { it.first == 0 && it.second.isNotBlank() }?.second
        }

    private fun secretStore(providerID: String, key: String): Boolean = try {
        val proc = ProcessBuilder(
            listOf("secret-tool", "store", "--label=Canopy AI Key") + attrs(providerID),
        ).start()
        proc.outputStream.use { it.write(key.toByteArray(Charsets.UTF_8)) }
        proc.inputStream.bufferedReader(Charsets.UTF_8).readText()
        proc.errorStream.bufferedReader(Charsets.UTF_8).readText()
        proc.waitFor() == 0
    } catch (_: Exception) {
        false
    }

    private fun secretClear(providerID: String) {
        try {
            val proc = ProcessBuilder(listOf("secret-tool", "clear") + attrs(providerID)).start()
            proc.waitFor()
        } catch (_: Exception) {
            // 没有 secret-tool：兜底文件删掉即可。
        }
    }

    private fun clearLegacyKey() {
        for (legacy in listOf(legacyAttrs, oldBrandAttrs)) {
            try {
                ProcessBuilder(listOf("secret-tool", "clear") + legacy).start().waitFor()
            } catch (_: Exception) {
                // 旧品牌条目可能不存在；文件兜底在下面统一删除。
            }
        }
        keyFile("").delete()
    }

    private fun writeKeyFile(providerID: String, key: String): String? = try {
        val f = keyFile(providerID)
        f.parentFile?.mkdirs()
        val path = f.toPath()
        java.nio.file.Files.writeString(path, key, Charsets.UTF_8)
        java.nio.file.Files.setPosixFilePermissions(
            path,
            setOf(java.nio.file.attribute.PosixFilePermission.OWNER_READ, java.nio.file.attribute.PosixFilePermission.OWNER_WRITE),
        )
        null
    } catch (e: Exception) {
        e.message ?: e.javaClass.simpleName
    }

    fun saveKey(providerID: String, key: String): String? {
        if (key.contains('\n')) return "key 不能包含换行"
        if (secretStore(providerID, key)) {
            keyFile(providerID).delete()
            return null
        }
        return writeKeyFile(providerID, key)
    }

    fun whereStored(providerID: String): String =
        if (keyFile(providerID).isFile) L10n.t("cmp.ai.storedFile") else L10n.t("cmp.ai.storedSecret")

    fun loadKey(providerID: String): String? {
        if (providerID.isBlank()) return legacySecret() ?: readKeyFile("")
        secretLookupForProvider(providerID)?.let { return it.second }
        return readKeyFile(providerID)
    }

    /**
     * 旧全局 key 只在启动时迁移到当时配置的 provider/endpoint 身份；之后不再让其他渠道回退读取，
     * 否则切换到 Anthropic 等端点时可能把旧 DeepSeek key 发去错误服务。
     */
    fun migrateLegacyKey(providerID: String): Boolean {
        if (providerID.isBlank()) return false
        if (secretLookupForProvider(providerID) != null || keyFile(providerID).isFile) return false
        val legacy = legacySecret() ?: readKeyFile("") ?: return false
        if (saveKey(providerID, legacy) != null) return false
        // 已复制进 provider 身份后才清理旧全局条目，避免下次启动把用户已删除的 key 又迁回来。
        clearLegacyKey()
        return true
    }

    private fun readKeyFile(providerID: String): String? = try {
        keyFile(providerID).takeIf { it.isFile }?.readText(Charsets.UTF_8)?.trim()?.takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }

    fun clearKey(providerID: String) {
        secretClear(providerID)
        keyFile(providerID).delete()
    }

    // 旧调用点兼容：迁移期仍可读写全局 key。
    fun saveKey(key: String): String? = saveKey("", key)
    fun whereStored(): String = whereStored("")
    fun loadKey(): String? = loadKey("")
    fun clearKey() = clearKey("")
}

/** settings.conf 的单键合并（只替换/追加 [key]，其余行原样保留；与 mergeLanguageInto 同纪律）。 */
fun mergeKeyInto(existing: String, key: String, value: String): String {
    val out = existing.lines().filterNot { line -> line.substringBefore('=').trim() == key }
    return (out + "$key=$value").joinToString("\n") + "\n"
}

/** settings.conf 读写（~/.config/canopy/settings.conf；ai.* 合并纪律见 AiSettings）。 */
object ConfStore {
    private val writeLock = Any()
    private val confFile: File
        get() {
            val xdg = System.getenv("XDG_CONFIG_HOME") ?: System.getProperty("user.home") + "/.config"
            // 品牌升级：旧的 ~/.config/deepDolphin 整目录搬过来（皮肤 / 语言 / 定时档 / key 文件一个字节不动）
            val dir = migratedDir(File(xdg), "canopy")
            return File(dir, "settings.conf").also { it.parentFile?.mkdirs() }
        }

    fun read(): String = synchronized(writeLock) { if (confFile.isFile) confFile.readText() else "" }

    /** 配置目录（~/.config/canopy；XDG 可改）。 */
    fun dir(): File = confFile.parentFile!!.also { it.mkdirs() }

    /** 调用方已持有 writeLock；同目录临时文件 + 原子替换，避免半份配置被别的进程读到。 */
    private fun writeLocked(text: String): String? = try {
        val target = confFile
        val tmp = File(target.parentFile, target.name + ".tmp")
        java.nio.file.Files.writeString(tmp.toPath(), text, Charsets.UTF_8)
        try {
            java.nio.file.Files.move(
                tmp.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
        null
    } catch (e: Exception) {
        e.message
    }

    fun writeAi(cfg: AiSettings): String? = synchronized(writeLock) {
        writeLocked(AiSettings.mergeInto(read(), cfg))
    }

    fun readAi(): AiSettings = AiSettings.fromConf(read())

    /** 定时更新（update.* 独立节，mac "update.autoHours" UserDefaults 键的 conf 对位）。 */
    fun writeAuto(cfg: AutoUpdateSettings): String? = synchronized(writeLock) {
        writeLocked(AutoUpdateSettings.mergeInto(read(), cfg))
    }

    fun readAuto(): AutoUpdateSettings = AutoUpdateSettings.fromConf(read())

    /** 界面语言（app.language 独立键节，mac UserDefaults "app.language" 对位）。 */
    fun writeLanguage(lang: AppLanguage): String? = synchronized(writeLock) {
        writeLocked(L10n.mergeLanguageInto(read(), lang))
    }

    /** 通用单键读写（app.skin 等独立键节；只动自己的键，其余行原样保留）。 */
    fun writeKey(key: String, value: String): String? = synchronized(writeLock) {
        writeLocked(mergeKeyInto(read(), key, value))
    }

    fun readKey(key: String): String? = read().lines().mapNotNull { line ->
        val i = line.indexOf('=')
        if (i > 0) line.substringBefore('=').trim() to line.substringAfter('=', "").trim() else null
    }.toMap()[key]
}

/**
 * 设置页（mac 原生 Settings scene 的 Linux 对位；侧栏最底部「设置」进入）。
 * 对位 AppSettingsView 的 TabView：通用 / AI / 自动化 / 关于（ScheduleCard 收编为第四 tab 前的
 * 「自动化随后续批收编」已于本批落地）。
 */
@Composable
fun SettingsPage(model: AppModel) {
    var tab by remember { mutableStateOf(0) }
    // 菜单「关于 / 帮助」先切到「关于」tab（索引 3），子 tab 由 AboutPane 按同一请求选定；
    // 原来只有 AboutPane 订阅，而它要等「关于」tab 组合后才存在——帮助菜单因此落到「通用」
    LaunchedEffect(Unit) {
        DocsNav.request.collect { kind -> if (kind != null) tab = 3 }
    }
    // 版面：标题 → 贯通内容区宽度的页签条（Fluent Pivot）→ 可滚动的内容
    Column(Modifier.fillMaxSize()) {
        Text(L10n.t("toolbar.settings"), style = Type.title, modifier = Modifier.padding(horizontal = Space.xl, vertical = Space.lg))
        Pivot(
            listOf(L10n.t("settings.general"), L10n.t("settings.ai"), L10n.t("settings.automation"), L10n.t("settings.about")),
            selected = tab,
            onSelect = { tab = it },
        )
        ScrollColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = Space.xl, vertical = Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            // 页签内容切换是**硬切**，不包进入过渡：Animatable 驱动的图形层过渡在本环境会叠印过期层
            //（详见 Interactions.kt「为什么没有 enterMotion」）；下划线的滑动在 Pivot 里，那个量过是好的
            when (tab) {
                0 -> GeneralPane()
                1 -> AiSettingsPane(model)
                2 -> SchedulePane(model)
                else -> AboutPane()
            }
        }
    }
}

/**
 * 通用 tab：语言选择器（mac GeneralTab Picker 对位：简体中文/English/繁體中文/日本語，
 * 即时生效——L10n.language 是 Compose 状态，一翻全界面）+ 自启动
 * （XDG autostart；仅打包安装态可开——gradle run 无客户端入口）。
 */
@Composable
private fun GeneralPane() {
    AppearanceCard()
    LanguageCard()
    ReducedMotionCard()
    AutostartCard()
}

/**
 * 外观卡（namethatui.com/styles 全风格主题；flat design 按用户要求除外）。
 * ChoicePill 行 + 三色预览点（底 / 卡片 / 强调），即点即换——令牌是全局状态，一换全界面重组。
 */
@Composable
private fun AppearanceCard() {
    val current = Skins.current.id
    var message by remember { mutableStateOf<String?>(null) }
    GlassCard(Modifier.fillMaxWidth()) {
        Text(L10n.t("cmp.settings.appearance"), style = Type.section)
        Spacer(Modifier.height(Space.sm))
        Skins.all.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), modifier = Modifier.padding(vertical = Space.xs)) {
                row.forEach { skin ->
                    val selected = skin.id == current
                    // 可点就该有 hover 反馈：chip 只原地提亮（Card→CardHover，Pivot/IconButton 同一笔
                    // 令牌动画），不上浮——lift 是给可点卡片的
                    val interaction = remember { MutableInteractionSource() }
                    Row(
                        Modifier
                            .subtleLayer(
                                interaction,
                                radius = Radius.control,
                                idle = if (selected) Palette.Accent else Palette.Card,
                                hover = if (selected) Palette.AccentHover else Palette.CardHover,
                                pressed = if (selected) pressedOf(Palette.Accent, Palette.OnAccent) else Palette.CardPressed,
                            )
                            .clickable(interactionSource = interaction, indication = null) { message = Skins.select(skin.id) }
                            .padding(horizontal = Space.md, vertical = Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 三色预览点：底 / 卡片 / 强调——一眼看出这套皮肤的成色
                        listOf(skin.bgBase, skin.card, skin.accent).forEach { c ->
                            androidx.compose.foundation.layout.Box(
                                Modifier
                                    .padding(end = Space.xs)
                                    .size(9.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .border(Material.borderWidth.coerceAtMost(1.dp), Palette.StrokeHover, RoundedCornerShape(999.dp))
                                    .background(c),
                            )
                        }
                        Spacer(Modifier.width(Space.xs))
                        Text(
                            if (L10n.language == AppLanguage.EN) skin.titleEn else skin.titleZh,
                            style = Type.label,
                            color = if (selected) Palette.OnAccent else Palette.TextSecondary,
                        )
                    }
                }
            }
        }
        message?.let {
            Spacer(Modifier.height(Space.sm))
            Text(it, style = Type.micro, color = Palette.AmberText)
        }
    }
}

/** 语言卡（mac GeneralTab 第一 Section：Picker → CMP 用 ChoicePill 行，选中即写 settings.conf）。 */
@Composable
private fun LanguageCard() {
    // 读 L10n.language（Compose 状态）：别处切了语言这里同步高亮
    val current = L10n.language
    var message by remember { mutableStateOf<String?>(null) }
    GlassCard(Modifier.fillMaxWidth()) {
        Text(L10n.t("settings.language"), style = Type.section)
        Spacer(Modifier.height(Space.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            AppLanguage.entries.forEach { lang ->
                // label 永远用本名显示（mac 同款——语言名不参与翻译）
                ChoicePill(lang.label, selected = current == lang) {
                    val err = L10n.setLanguage(lang)
                    message = err?.let { L10n.t("cmp.settings.languageWriteFailed", it) }
                }
            }
        }
        message?.let {
            Spacer(Modifier.height(Space.sm))
            Text(it, style = Type.micro, color = Palette.AmberText)
        }
    }
}

/** 减少动态效果：颜色/透明度反馈保留，位移、展开与过渡时长归零。 */
@Composable
private fun ReducedMotionCard() {
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val requests = remember { Channel<Boolean>(Channel.CONFLATED) }
    LaunchedEffect(Unit) {
        for (enabled in requests) {
            message = withContext(Dispatchers.IO) { ConfStore.writeKey("app.reducedMotion", enabled.toString()) }
        }
    }
    GlassCard(Modifier.fillMaxWidth()) {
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
                    scope.launch { requests.send(enabled) }
                },
            )
        }
        message?.let {
            Spacer(Modifier.height(Space.sm))
            Text(L10n.t("cmp.settings.writeFailed", it), style = Type.micro, color = Palette.AmberText)
        }
    }
}

/** 自启动卡（mac GeneralTab 第二 Section 的 Linux XDG 对位）。 */
@Composable
private fun AutostartCard() {
    val dir = remember { SysInt.autostartDir() }
    val probe by produceState<Pair<String?, Boolean>?>(initialValue = null) {
        value = withContext(Dispatchers.IO) {
            autostartEntry() to (File(dir, "canopy.desktop").isFile || File(dir, LEGACY_AUTOSTART_FILE).isFile)
        }
    }
    val entry = probe?.first
    // 旧品牌的自启条目也算「开着」——它确实会在开机时拉起程序；开关一动，旧条目就被新条目替换掉
    var enabled by remember { mutableStateOf(false) }
    LaunchedEffect(probe) { probe?.let { enabled = it.second } }
    var message by remember { mutableStateOf<String?>(null) }
    GlassCard(Modifier.fillMaxWidth()) {
        Text(L10n.t("cmp.settings.autostartShort"), style = Type.section)
        Spacer(Modifier.height(Space.sm))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(L10n.t("settings.autostartToggle"), style = Type.body)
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
                colors = fluentSwitchColors(),
                checked = enabled && entry != null,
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
                enabled = entry != null,
            )
        }
        message?.let {
            Spacer(Modifier.height(Space.sm))
            Text(it, style = Type.micro, color = Palette.TextSecondary)
        }
    }
}

/** 自启入口探测：打包态 cmdline[0] = launcher（canopy）；gradle run = java → 不可用。 */
internal fun autostartEntry(): String? {
    val first = runCatching {
        File("/proc/self/cmdline").readBytes().toString(Charsets.UTF_8)
            .split('\u0000').firstOrNull { it.isNotBlank() }
    }.getOrNull() ?: return null
    return SysInt.autostartClientEntry(first)?.takeIf { File(it).name == "canopy" }
}

/**
 * 自动化 tab（mac AppSettingsView 第四 tab 的 ScheduleCard 对位，AISettingsView.swift:257-284
 * 原文形态：grouped 卡片 + 间隔选择器 + 两条说明，无保存按钮——立即生效）。
 * 本版多一个轨道选择（浅/深，任务口径「定时浅/深更新」）；mac 版只有浅轨道
 * （runScheduledUpdate 固定 deep: false）——差异如实写进卡片说明，不冒充同款。
 */
@Composable
internal fun SchedulePane(model: AppModel) {
    var cfg by remember { mutableStateOf<AutoUpdateSettings?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { cfg = withContext(Dispatchers.IO) { model.autoUpdateSettings() } }
    if (cfg == null) {
        GlassCard(Modifier.fillMaxWidth()) { Text(L10n.t("cmp.settings.loading"), style = Type.body.copy(color = Palette.TextSecondary)) }
        return
    }
    val current = cfg ?: return

    fun apply(next: AutoUpdateSettings) {
        cfg = next
        val err = model.setAutoUpdate(next)
        message = when {
            err != null -> L10n.t("cmp.schedule.writeFailed", err)
            next.hours <= 0 -> L10n.t("cmp.schedule.disabledOk")
            else -> L10n.t("cmp.schedule.enabledOk", next.hours, L10n.t(if (next.deep) "bulk.deepWord" else "bulk.shallowWord"))
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Text(L10n.t("schedule.label"), style = Type.section)
        Spacer(Modifier.height(Space.sm))
        Text(L10n.t("cmp.schedule.interval"), style = Type.micro, color = Palette.TextSecondary)
        Spacer(Modifier.height(Space.xs))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            AutoUpdateSettings.HOUR_CHOICES.forEach { h ->
                val label = L10n.t(when (h) { 0 -> "schedule.off"; 1 -> "schedule.h1"; 3 -> "schedule.h3"; 6 -> "schedule.h6"; 12 -> "schedule.h12"; 24 -> "schedule.h24"; else -> return@forEach })
                ChoicePill(label, selected = current.hours == h) { apply(current.copy(hours = h)) }
            }
        }
        Spacer(Modifier.height(Space.md))
        Text(L10n.t("cmp.schedule.track"), style = Type.micro, color = Palette.TextSecondary)
        Spacer(Modifier.height(Space.xs))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            ChoicePill(L10n.t("cmp.schedule.trackShallow"), selected = !current.deep) { apply(current.copy(deep = false)) }
            ChoicePill(L10n.t("cmp.schedule.trackDeep"), selected = current.deep) { apply(current.copy(deep = true)) }
        }
        Spacer(Modifier.height(Space.md))
        Text(L10n.t("cmp.schedule.note1"), style = Type.micro, color = Palette.TextSecondary)
        Text(L10n.t("cmp.schedule.note2"), style = Type.micro, color = Palette.TextSecondary)
        Text(
            L10n.t("cmp.schedule.macDiff"),
            style = Type.micro, color = Palette.TextTertiary,
        )
        message?.let {
            Spacer(Modifier.height(Space.sm))
            Text(it, style = Type.body.copy(color = if (it.contains("✓")) Palette.GreenText else Palette.AmberText))
        }
    }
}

/**
 * 选择胶囊（间隔 / 轨道 / 语言 / 关于子页签 / AI provider 共用）：chip 档令牌（控制圆角 + h12/v6），
 * 选中 accent 底配 OnAccent 字——accent 是亮蓝，白字压上去只有 2:1。
 * hover 只原地提亮（未选中 Card→CardHover，选中 Accent→AccentHover，与 FluentButton 主按钮
 * 同一笔令牌动画），不上浮——lift 是给可点卡片的。
 */
@Composable
internal fun ChoicePill(label: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val layer = Modifier.subtleLayer(
        interaction,
        radius = Radius.control,
        idle = if (selected) Palette.Accent else Palette.Card,
        hover = if (selected) Palette.AccentHover else Palette.CardHover,
        pressed = if (selected) pressedOf(Palette.Accent, Palette.OnAccent) else Palette.CardPressed,
    )
    Text(
        label, style = Type.body,
        color = if (selected) Palette.OnAccent else Palette.TextSecondary,
        modifier = layer
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = Badge.chipPadH, vertical = Badge.chipPadV),
    )
}

/** AI tab：models.dev 渠道/模型/协议目录 + 每渠道 key + 系统 agent；key 纪律与诚实降级不变。 */
/**
 * AI Agent 集成卡（2026-11-28，用户：安装客户端后，在设置里就能启用 agent 的能力——
 * cli、skill 和 mcp 直接安装到、或被 agent 识别到启用）。引擎有三个现成出口
 * （cambium 命令、cambium mcp 服务、cambium skill install），这张卡把它们接到
 * agent 实际读取的位置：PATH 上的 cambium、Claude Code / Codex 的 MCP 配置、
 * ZCode / Agents 的技能目录。动作全部走 canopy.agent（纯函数判据见 AgentIntegrationTest）；
 * 改用户的 agent 配置是写用户数据——引擎侧已做原子写 + 首次备份，这里只负责如实回执。
 */
@Composable
private fun AgentIntegrationCard(model: AppModel) {
    var status by remember { mutableStateOf<canopy.agent.AgentIntegrationStatus?>(null) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun refresh() {
        scope.launch {
            busyId = "probe"
            try {
                status = canopy.agent.probeAgentIntegration()
            } catch (e: Exception) {
                message = L10n.t("cmp.agent.failed", e.message ?: e.javaClass.simpleName)
            } finally {
                busyId = null
            }
        }
    }
    LaunchedEffect(Unit) { refresh() }

    fun run(id: String, label: String, action: () -> String?) {
        scope.launch {
            busyId = id
            val err = withContext(Dispatchers.IO) { action() }
            message = if (err == null) L10n.t("cmp.agent.done", label) else L10n.t("cmp.agent.failed", err)
            busyId = null
            refresh()
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Text(L10n.t("cmp.agent.title"), style = Type.section)
        Spacer(Modifier.height(Space.xs))
        MarkdownText(L10n.t("cmp.agent.note"), style = Type.micro)
        Spacer(Modifier.height(Space.sm))
        val st = status
        if (st == null) {
            Text(L10n.t("cmp.agent.probing"), style = Type.body.copy(color = Palette.TextSecondary))
        } else {
            // ① CLI：PATH 上的 cambium。没有就给一个安装动作（应用镜像捆绑的引擎 → ~/.local/bin）。
            val cliStatus = when {
                st.cliFound -> L10n.t("cmp.agent.cliOk", st.cliVersion.ifBlank { st.cliPath })
                else -> L10n.t("cmp.agent.cliMissing")
            }
            Text(L10n.t("cmp.agent.cli"), style = Type.card.copy(color = Palette.TextPrimary))
            Text(cliStatus, style = Type.micro.copy(color = Palette.TextSecondary))
            if (!st.cliFound && st.bundledLauncher != null) {
                ActionText(L10n.t("cmp.agent.cliInstall"), Palette.AccentText, enabled = busyId == null) {
                    run("cli", L10n.t("cmp.agent.cli")) { canopy.agent.installCli(java.io.File(System.getProperty("user.home")), st.bundledLauncher) }
                }
            }
            Spacer(Modifier.height(Space.sm))
            // ②③ 各 agent 挂载点：MCP 注册（Claude Code / Codex）与 Skill 安装（ZCode / Agents）。
            // MCP 用 PATH 上的 cambium（没有 CLI 就先装——注册动作自带保底）；Skill 调引擎命令，
            // SKILL.md 的正文只有引擎一个出处。
            st.targets.forEach { t ->
                val label = L10n.t(t.target.labelKey)
                val installed = t.installed
                Text(label, style = Type.card.copy(color = Palette.TextPrimary))
                Text(
                    L10n.t(if (installed) "cmp.agent.registered" else "cmp.agent.notRegistered"),
                    style = Type.micro.copy(color = if (installed) Palette.ShallowText else Palette.TextSecondary),
                )
                if (!installed && busyId == null) {
                    val actionLabel = L10n.t(if (canopy.agent.targetKind(t.target) == canopy.agent.AgentKind.SKILL) "cmp.agent.skillInstall" else "cmp.agent.register")
                    ActionText(actionLabel, Palette.AccentText, enabled = busyId == null) {
                        run(t.target.id, label) {
                            if (canopy.agent.targetKind(t.target) == canopy.agent.AgentKind.SKILL) {
                                canopy.agent.installSkill(t.target, model.engine.bin)
                            } else {
                                // PATH 上没有 cambium 就先装 CLI（捆绑引擎存在才有得装）——
                                // 注册本身只需要配置里有 "cambium" 这个入口名
                                if (!st.cliFound && st.bundledLauncher != null) {
                                    canopy.agent.installCli(java.io.File(System.getProperty("user.home")), st.bundledLauncher)
                                }
                                canopy.agent.registerMcp(t.target, "cambium")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(Space.xs))
            }
        }
        message?.let {
            Spacer(Modifier.height(Space.xs))
            Text(it, style = Type.micro.copy(color = Palette.TextSecondary))
        }
    }
}

@Composable
fun AiSettingsPane(model: AppModel, showLegacyAgentCard: Boolean = true) {
    var saved by remember { mutableStateOf<AiSettings?>(null) }
    val home = remember { File(System.getProperty("user.home")) }
    LaunchedEffect(Unit) { saved = withContext(Dispatchers.IO) { ConfStore.readAi() } }
    if (saved == null) {
        GlassCard(Modifier.fillMaxWidth()) { Text(L10n.t("cmp.settings.loading"), style = Type.body.copy(color = Palette.TextSecondary)) }
        return
    }
    val loaded = saved ?: return
    var snapshot by remember { mutableStateOf<CatalogSnapshot?>(null) }
    var provider by remember { mutableStateOf(loaded.providerID) }
    var model_ by remember { mutableStateOf(loaded.model) }
    var baseURL by remember { mutableStateOf(loaded.baseURL) }
    var customBaseURL by remember { mutableStateOf(loaded.baseURL) }
    var apiFormat by remember { mutableStateOf(loaded.apiFormat) }
    var customEndpoint by remember { mutableStateOf(loaded.customEndpoint) }
    var apiKey by remember { mutableStateOf("") } // 不回填明文；切换渠道时也清空，避免把 key 存错渠道
    var message by remember { mutableStateOf<String?>(null) }
    var busyTest by remember { mutableStateOf(false) }
    var busySave by remember { mutableStateOf(false) }
    var busyCatalog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val editorEnabled = !busySave && !busyTest

    val catalog = snapshot?.catalog
    val selection = catalog?.selection(provider, model_, apiFormat)
    val currentProvider = selection?.provider
    val selectedModel = selection?.model
    val resolvedFormat = if (customEndpoint) apiFormat else selection?.format ?: apiFormat
    val catalogEndpoint = selection?.endpoint
    val effectiveBaseURL = if (customEndpoint) customBaseURL.trim() else catalogEndpoint ?: baseURL.trim()
    val keyId = SecretStore.keyIdentity(provider, effectiveBaseURL, customEndpoint)
    val providerLabel = currentProvider?.name ?: if (provider == "mock") L10n.t("cmp.ai.providerMock") else provider
    val keyScope = if (customEndpoint && effectiveBaseURL.isNotBlank()) "$providerLabel · $effectiveBaseURL" else providerLabel
    val providerOptions = remember(catalog, provider, L10n.language) {
        buildList {
            catalog?.providers?.forEach { p ->
                val hasEndpoint = !p.api.isNullOrBlank() || p.models.any { it.endpoints.isNotEmpty() }
                add(p.id to p.name + if (hasEndpoint) "" else " · ${L10n.t("cmp.ai.needsCustom")}")
            }
            // 目录升级/删除后仍让旧配置可见；不静默换渠道或换 key 身份。
            if (provider !in (catalog?.providers?.map { it.id } ?: emptyList()) && provider != "custom") {
                add(provider to if (provider == "mock") L10n.t("cmp.ai.providerMock") else provider)
            }
            add("custom" to L10n.t("cmp.ai.customProvider"))
        }
    }
    val modelOptions = remember(currentProvider) {
        buildList {
            currentProvider?.models?.forEach { m -> add(m.id to "${m.name} · ${m.id}") }
        }
    }
    val formatOptions = remember(customEndpoint, currentProvider, selectedModel, apiFormat, L10n.language) {
        buildList {
            val supported = if (customEndpoint || currentProvider == null) {
                ApiFormat.entries
            } else {
                currentProvider.formatsFor(selectedModel)
            }
            supported.forEach { add(it.id to L10n.t("cmp.ai.format.${it.id}")) }
            // v1 旧配置可能显式选了目录未建议的格式；v2 模型级声明是硬边界，交给 effect 纠正。
            if (selectedModel?.endpoints.isNullOrEmpty() && apiFormat !in supported) {
                add(apiFormat.id to L10n.t("cmp.ai.format.${apiFormat.id}"))
            }
        }
    }

    fun syncCatalogEndpoint() {
        val endpoint = catalog?.selection(provider, model_, apiFormat)?.endpoint
        if (!endpoint.isNullOrBlank()) customBaseURL = endpoint
    }

    fun selectProvider(id: String) {
        val p = catalog?.provider(id)
        val previousEndpoint = effectiveBaseURL
        provider = id
        apiKey = ""
        message = null
        if (id == "custom") {
            customEndpoint = true
            customBaseURL = previousEndpoint
            model_ = ""
            apiFormat = ApiFormat.OPENAI_CHAT
        } else {
            val nextModel = p?.modelWithToolCall?.firstOrNull()?.id ?: p?.models?.firstOrNull()?.id ?: ""
            val suggested = p?.suggestedFor(p.model(nextModel)) ?: ApiFormat.suggest(id, null, null)
            val resolved = catalog?.selection(id, nextModel, suggested)
            model_ = nextModel
            apiFormat = resolved?.format ?: suggested
            baseURL = ""
            if (!customEndpoint) customBaseURL = resolved?.endpoint.orEmpty()
        }
    }

    fun selectModel(id: String) {
        val resolved = catalog?.selection(provider, id, apiFormat)
        model_ = id
        apiFormat = resolved?.format ?: apiFormat
        if (!customEndpoint) syncCatalogEndpoint()
    }

    fun selectFormat(format: ApiFormat) {
        apiFormat = format
        if (!customEndpoint) syncCatalogEndpoint()
    }

    suspend fun refreshCatalog() {
        if (busyCatalog) return
        busyCatalog = true
        try {
            val result = withContext(Dispatchers.IO) { ModelCatalogStore.refresh(home) }
            result.onSuccess { fresh ->
                snapshot = CatalogSnapshot(fresh, "cache", java.time.Instant.now().toString())
                message = L10n.t("cmp.ai.catalogRefreshed")
            }.onFailure {
                message = L10n.t("cmp.ai.catalogRefreshFailed", it.message ?: it.javaClass.simpleName)
            }
        } finally {
            busyCatalog = false
        }
    }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { ModelCatalogStore.load(home) }
        snapshot = loaded
        val loadedProvider = loaded.catalog.provider(provider)
        val loadedModel = loadedProvider?.model(model_)
            ?: loadedProvider?.modelWithToolCall?.firstOrNull()
            ?: loadedProvider?.models?.firstOrNull()
        if (model_.isBlank()) model_ = loadedModel?.id.orEmpty()
        apiFormat = loaded.catalog.selection(provider, model_, apiFormat).format
        val updated = loaded.updatedAt?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() }
        if (loaded.source == "bundled" || updated == null || updated.isBefore(java.time.Instant.now().minusSeconds(7 * 24 * 3600))) {
            refreshCatalog()
        }
    }

    LaunchedEffect(snapshot, provider, model_, apiFormat, customEndpoint) {
        if (!customEndpoint) syncCatalogEndpoint()
    }

    LaunchedEffect(resolvedFormat, customEndpoint) {
        if (!customEndpoint && apiFormat != resolvedFormat) apiFormat = resolvedFormat
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.md)) {
        MarkdownText(L10n.t("cmp.ai.keyNote"), style = Type.micro)

        GlassCard(Modifier.fillMaxWidth()) {
            Text(L10n.t("cmp.ai.provider"), style = Type.section)
            Spacer(Modifier.height(Space.sm))
            if (snapshot == null) {
                Text(L10n.t("cmp.ai.catalogLoading"), style = Type.body.copy(color = Palette.TextSecondary))
            } else {
                FluentSearchableDropdown(
                    options = providerOptions,
                    selectedKey = provider,
                    placeholder = L10n.t("cmp.ai.provider"),
                    onSelect = ::selectProvider,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = editorEnabled,
                )
                Spacer(Modifier.height(Space.xs))
                val currentSnapshot = snapshot
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            currentSnapshot?.source == "cache" && currentSnapshot.updatedAt != null ->
                                L10n.t("cmp.ai.catalogUpdated", currentSnapshot.updatedAt)
                            currentSnapshot?.source == "bundled" -> L10n.t("cmp.ai.catalogBundled")
                            else -> L10n.t("cmp.ai.catalogMissing")
                        },
                        style = Type.micro,
                        color = Palette.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    ActionText(
                        L10n.t("cmp.ai.refreshCatalog"),
                        Palette.AccentText,
                        enabled = !busyCatalog,
                    ) {
                        scope.launch { refreshCatalog() }
                    }
                }
            }

            Spacer(Modifier.height(Space.md))
            Text(L10n.t("cmp.ai.model"), style = Type.micro)
            Spacer(Modifier.height(Space.xs))
            if (modelOptions.isEmpty()) {
                Text(L10n.t("cmp.ai.noModels"), style = Type.body.copy(color = Palette.TextSecondary))
            } else {
                FluentSearchableDropdown(
                    options = modelOptions,
                    selectedKey = model_,
                    placeholder = L10n.t("cmp.ai.manualModel"),
                    onSelect = ::selectModel,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = editorEnabled,
                    overrideLabel = model_.takeIf { currentProvider?.model(it) == null },
                )
            }
            selectedModel?.let { m ->
                Spacer(Modifier.height(Space.sm))
                AiModelFacts(m)
            }

            Spacer(Modifier.height(Space.md))
            Text(L10n.t("cmp.ai.baseUrl"), style = Type.micro)
            Spacer(Modifier.height(Space.xs))
            Text(
                effectiveBaseURL.ifBlank { L10n.t("cmp.ai.noEndpoint") },
                style = Type.body,
                color = if (effectiveBaseURL.isBlank()) Palette.AmberText else Palette.TextPrimary,
            )
            if (!customEndpoint && currentProvider != null) {
                val suggested = currentProvider.suggestedFor(selectedModel)
                Text(
                    L10n.t("cmp.ai.suggestedFormat", L10n.t("cmp.ai.format.${suggested.id}")),
                    style = Type.micro,
                    color = Palette.TextSecondary,
                )
            }
            Spacer(Modifier.height(Space.md))
            Text(L10n.t("cmp.ai.format"), style = Type.micro)
            Spacer(Modifier.height(Space.xs))
            FluentDropdown(
                options = formatOptions,
                selectedKey = resolvedFormat.id,
                placeholder = L10n.t("cmp.ai.format"),
                onSelect = { id -> ApiFormat.fromId(id)?.let(::selectFormat) },
                modifier = Modifier.fillMaxWidth(),
                enabled = editorEnabled,
            )
        }

        // 自定义区固定放在渠道/模型区之后：高级用户仍可覆盖端点、手填 model id、选任意兼容格式。
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L10n.t("cmp.ai.customEndpoint"), style = Type.section, modifier = Modifier.weight(1f))
                Switch(
                    checked = customEndpoint,
                    onCheckedChange = {
                        customEndpoint = it
                        if (it && customBaseURL.isBlank()) customBaseURL = effectiveBaseURL
                    },
                    colors = fluentSwitchColors(),
                    enabled = editorEnabled,
                )
            }
            Spacer(Modifier.height(Space.xs))
            Text(L10n.t("cmp.ai.customHint"), style = Type.micro, color = Palette.TextSecondary)
            Spacer(Modifier.height(Space.md))
            FieldRow(L10n.t("cmp.ai.baseUrl"), customBaseURL, enabled = customEndpoint && editorEnabled) { customBaseURL = it }
            Spacer(Modifier.height(Space.sm))
            FieldRow(L10n.t("cmp.ai.manualModel"), model_, enabled = editorEnabled) {
                model_ = it
                // v2 端点是模型级声明；手填目录外模型时不能沿用上一个模型的地址。
                if (!customEndpoint && currentProvider?.model(it) == null && currentProvider?.models?.any { m -> m.endpoints.isNotEmpty() } == true) {
                    baseURL = ""
                    customBaseURL = ""
                }
            }
            if (customEndpoint) {
                Spacer(Modifier.height(Space.sm))
                Text(L10n.t("cmp.ai.format"), style = Type.micro)
                Spacer(Modifier.height(Space.xs))
                FluentDropdown(
                    options = ApiFormat.entries.map { it.id to L10n.t("cmp.ai.format.${it.id}") },
                    selectedKey = resolvedFormat.id,
                    placeholder = L10n.t("cmp.ai.format"),
                    onSelect = { id -> ApiFormat.fromId(id)?.let(::selectFormat) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            Text(L10n.t("cmp.ai.apiKey"), style = Type.section)
            Spacer(Modifier.height(Space.xs))
            Text(
                L10n.t("cmp.ai.keyFor", keyScope),
                style = Type.micro,
                color = Palette.TextSecondary,
            )
            Spacer(Modifier.height(Space.sm))
            FieldRow(L10n.t("cmp.ai.apiKey"), apiKey, password = true, enabled = editorEnabled) { apiKey = it }
            ActionText(L10n.t("cmp.ai.clearKey"), Palette.TextSecondary, enabled = !busySave && !busyTest) {
                val clearingId = keyId
                scope.launch {
                    withContext(Dispatchers.IO) { SecretStore.clearKey(clearingId) }
                    apiKey = ""
                    message = L10n.t("cmp.ai.keyCleared")
                }
            }
            Spacer(Modifier.height(Space.md))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Button(
                    onClick = {
                        val saveProvider = provider
                        val saveModel = model_
                        val saveBaseURL = effectiveBaseURL
                        val saveFormat = resolvedFormat
                        val saveCustom = customEndpoint
                        val saveKeyId = SecretStore.keyIdentity(saveProvider, saveBaseURL, saveCustom)
                        val enteredKey = apiKey.trim()
                        busySave = true
                        scope.launch {
                            try {
                                val (err, keyErr, where) = withContext(Dispatchers.IO) {
                                    Triple(
                                        ConfStore.writeAi(AiSettings(saveProvider, saveModel, saveBaseURL, saveFormat, saveCustom)),
                                        enteredKey.takeIf { it.isNotEmpty() }?.let { SecretStore.saveKey(saveKeyId, it) },
                                        enteredKey.takeIf { it.isNotEmpty() }?.let { SecretStore.whereStored(saveKeyId) },
                                    )
                                }
                                message = when {
                                    err != null -> L10n.t("cmp.ai.saveFailed", err)
                                    keyErr != null -> L10n.t("cmp.ai.saveKeyFailed", keyErr)
                                    else -> L10n.t("cmp.ai.savedOk") + (where?.let { " " + it } ?: "")
                                }
                                if (keyErr == null && enteredKey.isNotEmpty()) apiKey = ""
                            } finally {
                                busySave = false
                            }
                        }
                    },
                    enabled = !busySave && !busyTest,
                    shape = RoundedCornerShape(Radius.control),
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent, contentColor = Palette.OnAccent),
                ) { Text(L10n.t("common.save")) }
                Button(
                    onClick = {
                        val testProvider = provider
                        val testModel = model_
                        val testBaseURL = effectiveBaseURL
                        val testFormat = resolvedFormat
                        val testCustom = customEndpoint
                        val testKeyId = SecretStore.keyIdentity(testProvider, testBaseURL, testCustom)
                        val enteredKey = apiKey.trim()
                        busyTest = true
                        val operationId = model.aiOperations.begin(AiOperationKind.CONNECTIVITY_TEST, "AI 设置", "连通性测试")
                        var finalStatus = AiOperationStatus.SUCCEEDED
                        var finalMessage = "连通"
                        scope.launch {
                            try {
                                val key = enteredKey.ifBlank { withContext(Dispatchers.IO) { SecretStore.loadKey(testKeyId) } } ?: ""
                                val cfg = AIConfig(testProvider, testModel, testBaseURL, key, testFormat, testCustom)
                                val engine = AIEngineFactory.create(cfg)
                                var why = ""
                                val ok = engine.isConfigured { why = it }
                                message = if (!ok) {
                                    finalStatus = AiOperationStatus.FAILED
                                    finalMessage = L10n.t("cmp.ai.notConfigured", why)
                                    finalMessage
                                } else {
                                    val r = engine.generate(GenerateRequest(system = "你是连通性探测器。", messages = listOf(ChatMessage.makeUser("回复「连通」两个字"))))
                                    if (r.ok) {
                                        L10n.t("cmp.ai.testOk", r.text.take(60))
                                    } else {
                                        finalStatus = AiOperationStatus.FAILED
                                        finalMessage = L10n.t("cmp.ai.testFailed", r.error)
                                        finalMessage
                                    }
                                }
                            } catch (e: Exception) {
                                finalStatus = AiOperationStatus.FAILED
                                finalMessage = L10n.t("cmp.ai.testFailed", e.message ?: e.javaClass.simpleName)
                                message = finalMessage
                            } finally {
                                model.aiOperations.finish(operationId, finalStatus, finalMessage)
                                busyTest = false
                            }
                        }
                    },
                    enabled = !busyTest && !busySave,
                    shape = RoundedCornerShape(Radius.control),
                ) { Text(if (busyTest) L10n.t("cmp.ai.testing") else L10n.t("cmp.ai.test")) }
            }
            // 状态行常驻高度：保存/测试结果回来时不再把下面的卡片往下推。
            Box(Modifier.fillMaxWidth().height(32.dp), contentAlignment = Alignment.CenterStart) {
                message?.let {
                    Text(it, style = Type.micro.copy(color = if (it.contains("✓") || it.startsWith(L10n.t("cmp.ai.testOk", ""))) Palette.GreenText else Palette.AmberText))
                }
            }
        }

        AgentIntegrationCard(model)
        if (showLegacyAgentCard) SystemAgentCard()
    }
}

@Composable
private fun AiModelFacts(m: CatalogModel) {
    val yes = L10n.t("cmp.ai.yes")
    val no = L10n.t("cmp.ai.no")
    val unknown = L10n.t("cmp.ai.unknown")
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            "${L10n.t("cmp.ai.toolCall")}: ${if (m.toolCall) yes else no} · " +
                "${L10n.t("cmp.ai.reasoning")}: ${if (m.reasoning) yes else no}",
            style = Type.micro,
            color = Palette.TextSecondary,
        )
        Text(
            "${L10n.t("cmp.ai.context")}: ${m.contextTokens?.toString() ?: unknown} · " +
                "${L10n.t("cmp.ai.output")}: ${m.outputTokens?.toString() ?: unknown}",
            style = Type.micro,
            color = Palette.TextSecondary,
        )
        Text(
            "${L10n.t("cmp.ai.cost")}: ${m.costInputPerMTok?.toString() ?: unknown} / ${m.costOutputPerMTok?.toString() ?: unknown}",
            style = Type.micro,
            color = Palette.TextSecondary,
        )
    }
}

/** 系统 agent 探测与后端选择：配置目录存在不等于可执行，写能力必须显式开放。 */
@Composable
private fun SystemAgentCard() {
    var discovery by remember { mutableStateOf<SystemAgentDiscovery?>(null) }
    var mode by remember { mutableStateOf("auto") }
    var selectedId by remember { mutableStateOf("") }
    var allowWrites by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            Triple(
                ConfStore.readKey("ai.agentBackend") ?: "auto",
                ConfStore.readKey("ai.systemAgentId") ?: "",
                ConfStore.readKey("ai.systemAgentAllowWrites") == "true",
            )
        }
        mode = loaded.first
        selectedId = loaded.second
        allowWrites = loaded.third
        discovery = withContext(Dispatchers.IO) { discoverSystemAgents() }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Text(L10n.t("cmp.agent.systemTitle"), style = Type.section)
        Spacer(Modifier.height(Space.xs))
        MarkdownText(L10n.t("cmp.agent.note"), style = Type.micro)
        Spacer(Modifier.height(Space.sm))
        val current = discovery
        if (current == null) {
            Text(L10n.t("cmp.agent.probing"), style = Type.body.copy(color = Palette.TextSecondary))
        } else if (current.agents.isEmpty()) {
            Text(L10n.t("cmp.agent.systemNone"), style = Type.body.copy(color = Palette.TextSecondary))
        } else {
            current.agents.forEach { agent ->
                Text("${agent.displayName} · ${agent.version.ifBlank { "?" }}", style = Type.card)
                Text(
                    "${L10n.t("cmp.agent.capabilities")}: ${agent.capabilities.joinToString(", ") { it.name.lowercase() }}",
                    style = Type.micro.copy(color = Palette.TextSecondary),
                )
                Spacer(Modifier.height(Space.xs))
            }
            Spacer(Modifier.height(Space.sm))
            Text(L10n.t("cmp.agent.backend"), style = Type.micro)
            FluentDropdown(
                options = listOf(
                    "auto" to L10n.t("cmp.agent.backendAuto"),
                    "koog" to L10n.t("cmp.agent.backendKoog"),
                    "system" to L10n.t("cmp.agent.backendSystem"),
                ),
                selectedKey = mode,
                placeholder = "",
                onSelect = {
                    mode = it
                    scope.launch(Dispatchers.IO) { ConfStore.writeKey("ai.agentBackend", it) }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Space.sm))
            Text(L10n.t("cmp.agent.selectAgent"), style = Type.micro)
            FluentDropdown(
                options = current.agents.map { it.id to it.displayName },
                selectedKey = selectedId.ifBlank { current.agents.first().id },
                placeholder = "",
                onSelect = {
                    selectedId = it
                    scope.launch(Dispatchers.IO) { ConfStore.writeKey("ai.systemAgentId", it) }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = allowWrites,
                    onCheckedChange = {
                        allowWrites = it
                        scope.launch(Dispatchers.IO) { ConfStore.writeKey("ai.systemAgentAllowWrites", it.toString()) }
                    },
                )
                Spacer(Modifier.width(Space.sm))
                Text(L10n.t("cmp.agent.allowWrites"), style = Type.body)
            }
        }
        current?.configuredButMissing?.takeIf { it.isNotEmpty() }?.let { missing ->
            Spacer(Modifier.height(Space.sm))
            Text(
                "${L10n.t("cmp.agent.configuredMissing")}: ${missing.joinToString(", ")}",
                style = Type.micro.copy(color = Palette.AmberText),
            )
        }
    }
}

/**
 * 关于 tab（mac AboutCombinedTab 对位）：版本与判据口径卡 + 四文档子 tab
 * （关于/帮助/开源感谢/更新日志，对位 mac DocsPages 四语言内容——L10n.doc 随语言取）。
 * 一次只渲染当前子 tab 的文档；内容是静态文本，切 tab 不重跑引擎。
 * 渲染走原生 MarkdownText（不起 WebView）。
 */
@Composable
private fun AboutPane() {
    var docTab by remember { mutableStateOf(DocKind.ABOUT) }
    // 菜单深开的请求在这里消费：切到对应子 tab 后清空（否则下次进设置页会再跳一次）
    LaunchedEffect(Unit) {
        DocsNav.request.collect { kind -> kind?.let { docTab = it; DocsNav.request.value = null } }
    }
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painterResource("icon/canopy.png"),
                contentDescription = null,
                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(Radius.card)),
            )
            Spacer(Modifier.width(Space.md))
            Column {
                Text("Canopy", style = Type.section)
                Text(L10n.t("cmp.about.versionLine"), style = Type.body.copy(color = Palette.TextSecondary))
            }
        }
        Spacer(Modifier.height(Space.sm))
        MarkdownText(L10n.t("cmp.about.criteriaNote"), style = Type.micro.copy(color = Palette.TextTertiary))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        DocKind.entries.forEach { kind ->
            ChoicePill(L10n.t(kind.titleKey), selected = docTab == kind) { docTab = kind }
        }
    }
    // 原生 Markdown 渲染（不起 WebView）；文档是 Markdown，原样显示会满屏 ## 和 **
    MarkdownText(L10n.doc(docTab), Modifier.fillMaxWidth().heightIn(min = 320.dp))
}

@Composable
private fun FieldRow(
    label: String,
    value: String,
    password: Boolean = false,
    enabled: Boolean = true,
    onChange: (String) -> Unit,
) {
    Column {
        Text(label, style = Type.micro)
        OutlinedTextField(
            colors = fluentTextFieldColors(),
            value = value,
            onValueChange = onChange,
            singleLine = true,
            enabled = enabled,
            visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            modifier = Modifier.fillMaxWidth(),
            textStyle = Type.body,
        )
    }
}

/**
 * AI 报告 sheet（对位 mac AIResultSheet/AgentView：没有独立入口、没有「AI 助手」按钮——
 * AI 融进操作：深/浅更新完成后就地「AI 解读」、仪表盘/详情页的「项目群说明/项目说明」
 * 都带着预填任务打开（GraphChrome initialTask 同语义；mac GroupBriefButton/ProjectBriefButton 对位）。
 * 作用域跟随侧栏选中；最新一条回答走 Markdown 排版（AIResultSheet 的报告形态），
 * 底部输入行可就地追问（多轮）。
 */
@Composable
fun AgentSheet(model: AppModel, present: Boolean) {
    // 关闭时任务 / 标题先清空、窗口还在播退场：留住最后一次给退场那几帧
    val task = retainLast(model.agentTask.collectAsState().value)
    val title = retainLast(model.agentTitle.collectAsState().value)
    val selected = retainLast(model.selectedProject.collectAsState().value)
    val projectCount = model.status.value?.projects?.size ?: 0
    val scopeLabel = selected ?: L10n.t("cmp.agent.scopeAll", projectCount)
    SheetPresence(present = present, onDismissRequest = { model.closeAgent() }) { motion ->
        SheetSurface(Modifier.fillMaxWidth(0.62f).fillMaxHeight(0.8f), motion) {
            Box(Modifier.fillMaxSize()) {
                AgentConversation(model, scopeLabel, task, title)
            }
        }
    }
}

@Composable
private fun AgentConversation(model: AppModel, scopeLabel: String, initialTask: String?, initialTitle: String?) {
    var draft by remember { mutableStateOf("") }
    var messages by remember { mutableStateOf(listOf<ChatMessage>()) }
    var busy by remember { mutableStateOf(false) }
    var errorBanner by remember { mutableStateOf<String?>(null) }
    var events by remember { mutableStateOf(listOf<String>()) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val cancelFlag = remember { java.util.concurrent.atomic.AtomicInteger(0) }
    var activeJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var activeCore by remember { mutableStateOf<canopy.ai.AgentCore?>(null) }
    var systemAgents by remember { mutableStateOf<List<SystemAgent>>(emptyList()) }

    LaunchedEffect(Unit) {
        systemAgents = withContext(Dispatchers.IO) { discoverSystemAgents().agents }
    }

    // 预填任务自动发送（AIResultSheet 的「打开即跑」对位）；只发一次（messages 空时）
    fun send(q: String) {
        if (q.isBlank() || busy) return
        draft = ""
        busy = true
        errorBanner = null
        cancelFlag.set(0)
        events = emptyList()
        val history = messages
        messages = history + ChatMessage.makeUser(q)
        val operationId = model.aiOperations.begin(AiOperationKind.AGENT, scopeLabel, initialTitle ?: "AI 对话")
        val job = scope.launch(Dispatchers.Default) {
            val engine = model.engine
            val saved = ConfStore.readAi()
            val key = withContext(Dispatchers.IO) { SecretStore.loadKey(SecretStore.keyIdentity(saved)) } ?: ""
            val cfg = AIConfig(saved.providerID, saved.model, saved.baseURL, key, saved.apiFormat, saved.customEndpoint)
            val engineBin = model.engine.bin.ifBlank { engineBinPath() }
            val core = AgentCore(engineBin) { cfg ->
                UiAgentBackend.create(engineBin, cfg, systemAgents)
            }
            activeCore = core
            var finalStatus = AiOperationStatus.SUCCEEDED
            var finalMessage = "AI 回答完成"
            var finalDetail: String? = null
            try {
                val (convo, err) = core.run(
                    engine, q, history, scopeLabel, cfg, cancelFlag,
                    sink = AiEventSink { event ->
                        events = (events + event.message).takeLast(200)
                        model.aiOperations.record(operationId, event)
                    },
                )
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    busy = false
                    if (err.isNotEmpty()) {
                        errorBanner = err
                        finalStatus = AiOperationStatus.FAILED
                        finalMessage = err
                        finalDetail = err
                    } else {
                        messages = convo
                        finalDetail = convo.lastOrNull()?.text
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                finalStatus = AiOperationStatus.CANCELLED
                finalMessage = "AI 请求已取消"
                throw e
            } catch (e: Exception) {
                finalStatus = AiOperationStatus.FAILED
                finalMessage = "AI 请求失败：${e.message}"
                finalDetail = finalMessage
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    busy = false
                    errorBanner = finalMessage
                }
            } finally {
                model.aiOperations.finish(operationId, finalStatus, finalMessage, finalDetail)
                activeCore = null
                activeJob = null
            }
        }
        activeJob = job
    }

    LaunchedEffect(initialTask) {
        initialTask?.takeIf { messages.isEmpty() }?.let { send(it) }
    }

    // macOS AgentView 唯一的显式动效：新内容到来时用 200ms easeInOut 跟随到底部。
    val transcriptItemCount = (if (messages.isEmpty()) 1 else 0) + messages.size +
        (if (events.isNotEmpty()) 1 else 0) + (if (errorBanner != null) 1 else 0)
    LaunchedEffect(transcriptItemCount, errorBanner) {
        if (transcriptItemCount > 0) {
            listState.animateToLast(transcriptItemCount - 1)
        }
    }

    Column(Modifier.fillMaxSize().padding(Space.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                // 头部措辞按入口：说明入口给「项目群说明/项目说明」，更新解读与裸入口保持既有口径
                val head = initialTitle ?: if (initialTask != null) L10n.t("cmp.agent.readback") else "AI"
                Text("$head · $scopeLabel", style = Type.title)
                Text(L10n.t("cmp.agent.factNote"), style = Type.micro)
            }
            ActionText(L10n.t("agent.stop"), Palette.Amber, enabled = busy) {
                cancelFlag.set(1)
                activeCore?.cancel()
                activeJob?.cancel()
                busy = false
            }
            Spacer(Modifier.width(Space.sm))
            ActionText(L10n.t("common.close"), Palette.TextSecondary, enabled = true) { model.closeAgent() }
        }
        Spacer(Modifier.height(Space.md))
        // 消息区：每条消息一个 lazy item；长对话不再一次组合全部 Markdown。
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            if (messages.isEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Text(L10n.t("cmp.agent.noHistory"), style = Type.section.copy(color = Palette.TextSecondary))
                        Text(L10n.t("cmp.agent.noHistoryHint"), style = Type.body.copy(color = Palette.TextSecondary))
                    }
                }
            }
            itemsIndexed(messages, key = { idx, m -> "$idx-${m.role}-${m.toolCallId}" }) { _, m ->
                when (m.role) {
                    Role.user -> Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        Box(
                            Modifier.clip(RoundedCornerShape(10.dp)).background(Palette.Accent.copy(alpha = 0.18f))
                                .padding(Space.md)
                        ) { Text(m.text, style = Type.body) }
                    }
                    // 助手回答全部原生 Markdown（不再只给最新一条走 WebView）：不起 JCEF，
                    // 历史消息同样有代码块/列表/表格排版
                    Role.assistant -> GlassCard(Modifier.fillMaxWidth()) {
                        MarkdownText(m.text, Modifier.fillMaxWidth())
                    }
                    else -> if (m.isError) Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBox(FluentIcon.Warning, size = 14.dp, tint = Palette.AmberText)
                        Spacer(Modifier.width(Space.sm))
                        Text(m.text.take(120), style = Type.micro.copy(color = Palette.AmberText))
                    }
                }
            }
            if (events.isNotEmpty()) item {
                GlassCard(Modifier.fillMaxWidth()) {
                    events.takeLast(50).forEach { Text(it, style = Type.micro, color = Palette.TextSecondary) }
                }
            }
            errorBanner?.let { banner ->
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(banner, style = Type.body.copy(color = Palette.AmberText))
                    }
                }
            }
        }
        Spacer(Modifier.height(Space.md))
        // 输入行（脱窗缘呼吸）
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            OutlinedTextField(
                colors = fluentTextFieldColors(),
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text(L10n.t("cmp.agent.askPlaceholder"), style = Type.body.copy(color = Palette.TextSecondary)) },
                modifier = Modifier.weight(1f),
                textStyle = Type.body,
                enabled = !busy,
            )
            Spacer(Modifier.width(Space.sm))
            Button(
                onClick = {
                    val q = draft.trim()
                    if (q.isBlank() || busy) return@Button
                    send(q)
                },
                enabled = !busy && draft.isNotBlank(),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent, contentColor = Palette.OnAccent),
            ) { Text(if (busy) L10n.t("cmp.agent.thinkingShort") else L10n.t("agent.send")) }
        }
    }
}

/**
 * 滚到最后一项并保留 macOS 的 200ms easeInOut。Compose 1.13 的 animateScrollToItem 不暴露
 * animationSpec，因此先量出到列表末端的真实距离，再用 Animatable 逐帧提交原始滚动增量；新事件到来会
 * 取消上一段并从当前位置继续，不重头跳。
 */
internal suspend fun LazyListState.animateToLast(index: Int) {
    if (index <= 0) return
    val distance = scrollBy(1_000_000_000f)
    if (distance <= 0f) return
    scrollBy(-distance)
    val progress = Animatable(0f)
    var previous = 0f
    progress.animateTo(distance, animationSpec = standardTween()) {
        val delta = value - previous
        previous = value
        dispatchRawDelta(delta)
    }
}

/** 引擎 bin 的兜底解析（对话期探活缓存失效时的救急）。 */
private fun engineBinPath(): String =
    // 新名在前；MOONGIT_BIN / DEEPGIT_BIN 是上两版引擎的环境变量，用户 shell 里 export 过的照样认
    System.getenv("CAMBIUM_BIN") ?: System.getenv("MOONGIT_BIN") ?: System.getenv("DEEPGIT_BIN") ?: "cambium"
