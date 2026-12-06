// DirectoryPickerDialog.kt —— 目录选择对话框（**CMP 自绘**：跟客户端同一套 Fluent 令牌与动效）。
//
// 【为什么自绘】2026-12-06 用户最终定调：「选择文件目录这个统一一下，采用 cmp 的原生组件，
// 不再使用 OS 原生了，主题风格和客户端统一即可」。此前五版 OS 原生路全部出过问题：
// AWT FileDialog（文件可选）、Swing JFileChooser（Metal 自绘丑）、Gtk.FileChooserNative（绕 portal +
// 取消又弹第二层 = 「两层打开」）、portal 经 gdbus 编排（monitor stdout 块缓冲，Response 读不到 =
// 「选不上」）、平台分派三原生（mac/win 的路在这台机上没法验证）。自绘一条路：
// 跨平台一致、纯目录（列表里只有目录）、主题统一、进出场走 SheetPresence 与全客户端同一节奏。
//
// 交互（Finder 风格）：单击目录行进入浏览；浏览到目标后点「选择此目录」= 选**当前所在目录**；
// 向上 / 主目录按钮导航；起点 = 输入框当前值（seedFor 推导）。取消 / Esc = 不动输入框。
// 只读浏览（listFiles 不写盘——客户端零业务数据写入纪律）。
//
// 判据：预置推导 [seedFor]、列表排序 [sortDirs] 见 DirectoryPickerTest；源码守卫钉
// 「OS 原生命令不许回来」（osascript / powershell / gdbus / JFileChooser / FileDialog 全禁）。
package canopy.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 目录选择对话框。[present] = 显示（退场由 [SheetPresence] 播完才撤）；[current] = 输入框当前值
 * （起点）；[onPick] = 选中的目录绝对路径；[onDismiss] = 取消 / Esc。
 */
@Composable
fun DirectoryPickerDialog(
    present: Boolean,
    current: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val seed = seedFor(current)
    // 起点只在「打开」那一刻取一次：再打开是新组合，remember 重新初始化，天然回到新起点
    var dir by remember(present) { mutableStateOf(File(seed.directory ?: "/")) }
    var entries by remember(present) { mutableStateOf<List<File>?>(null) }
    // 【key 必须带 present】present 翻 true 时 remember(present) 把 entries 重置成新 State（null），
    // 但只挂 dir 的话——新旧 File 按路径 equals 相等，effect 不会重启，列表永远停在骨架
    //（2026-12-06 用户实测「打不开」）。present 进 key，翻 true 即重读。
    LaunchedEffect(present, dir) {
        entries = null
        entries = withContext(Dispatchers.IO) { listDirs(dir) }
    }
    SheetPresence(present = present, onDismissRequest = onDismiss) { motion ->
        SheetSurface(Modifier.width(560.dp).fillMaxHeight(0.72f), motion, verticalArrangement = Arrangement.spacedBy(Space.md)) {
            // ── 标题行 ──
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L10n.t("cmp.scan.pickTitle"), style = Type.section, modifier = Modifier.weight(1f))
                IconButton(FluentIcon.Dismiss, onClick = onDismiss)
            }
            // ── 导航行：上一级 / 主目录 / 当前路径 ──
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                IconButton(FluentIcon.ChevronUp, enabled = dir.parent != null, onClick = {
                    dir.parentFile?.let { dir = it }
                })
                IconButton(FluentIcon.Home, onClick = {
                    File(System.getProperty("user.home") ?: "/").takeIf { it.isDirectory }?.let { dir = it }
                })
                TruncatedText(dir.absolutePath, Modifier.weight(1f), style = Type.micro, color = Palette.TextSecondary, maxLines = 1)
            }
            // ── 目录列表（weight 归 LazyColumn 自己——它在 ColumnScope 外拿不到 weight）──
            Box(Modifier.weight(1f)) {
                val list = entries
                when {
                    list == null -> Column { repeat(5) { SkeletonCard(Modifier.fillMaxWidth().padding(vertical = Space.xs), height = 30.dp) } }
                    list.isEmpty() -> Text(
                        L10n.t("cmp.pick.empty"), style = Type.body.copy(color = Palette.TextTertiary),
                        modifier = Modifier.align(Alignment.Center).padding(Space.lg),
                    )
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(list, key = { it.absolutePath }) { entry ->
                            DirRow(entry, onClick = { dir = entry })
                        }
                    }
                }
            }
            Spacer(Modifier.height(Space.xs))
            // ── 按钮行 ──
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), modifier = Modifier.align(Alignment.End)) {
                FluentButton(text = L10n.t("common.cancel"), onClick = onDismiss)
                FluentButton(
                    text = L10n.t("cmp.pick.confirm"),
                    emphasis = Emphasis.Primary,
                    onClick = { onPick(dir.absolutePath) },
                )
            }
        }
    }
}

/** 目录行：文件夹图标 + 名字；悬停提亮、按下走按下面（与全应用同一套层反馈）。 */
@Composable
private fun DirRow(entry: File, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .subtleLayer(interaction, radius = Radius.control, idle = Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = Space.md, vertical = 7.dp),
    ) {
        IconBox(FluentIcon.FolderOpen, size = 16.dp, tint = Palette.TextSecondary)
        Spacer(Modifier.width(Space.sm))
        Text(entry.name, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
