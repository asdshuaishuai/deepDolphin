// MenuBar.kt —— 窗口内菜单条（mac 原生菜单栏 CommandMenu/CommandGroup 的 Linux 等价物）。
//
// Compose Desktop 无原生菜单栏；mac 的应用菜单（关于 / 设置 / 退出）、「操作」菜单
// 与「帮助」菜单（帮助文档 + 两个仓库入口）在这里以窗口顶部的 Fluent 菜单条对位。
// 刷新常驻菜单条右侧，更新只由工作条持有；操作菜单仅保留 AI 操作日志与全局停止更新，避免同一动作
// 在不同位置重复出现。快捷键仍与菜单共用 AppModel 的同一入口。

package canopy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow

/** 文档深开请求（帮助/关于菜单 → 设置页「关于」tab 的对应子 tab）；消费方取用后清空。 */
object DocsNav {
    val request = MutableStateFlow<DocKind?>(null)
    fun open(kind: DocKind) {
        request.value = kind
    }
}

/** 窗口内菜单条（mac 菜单栏命令的等价物；只在引擎就绪的主面板态出现）。 */
@Composable
fun AppMenuBar(model: AppModel, onQuit: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().height(44.dp).background(Palette.Sidebar)
            .padding(horizontal = Space.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MenuAnchor("Canopy") { close ->
            DropdownMenuItem(
                text = { Text(L10n.t("menu.about"), style = Type.body) },
                onClick = { model.goRoute(AppModel.Route.SETTINGS); DocsNav.open(DocKind.ABOUT); close() },
            )
            DropdownMenuItem(
                text = { Text(L10n.t("toolbar.settings"), style = Type.body) },
                onClick = { model.goRoute(AppModel.Route.SETTINGS); close() },
            )
            HorizontalDivider(color = Palette.Stroke)
            DropdownMenuItem(
                text = { Text(L10n.t("common.quit"), style = Type.body) },
                onClick = { close(); onQuit() },
            )
        }
        MenuAnchor(L10n.t("cmp.menu.operations")) { close ->
            DropdownMenuItem(
                text = { Text(L10n.t("cmp.ai.logTitle"), style = Type.body) },
                onClick = { model.openAiLog(); close() },
            )
            // 更新动作只由工作条持有；菜单不再复制一套。这里只保留需要全局触达的停止入口。
            // 没有更新在跑时禁用（mac .disabled(!model.canStopUpdate)）
            DropdownMenuItem(
                text = { Text(L10n.t("cmp.menu.stopUpdate"), style = Type.body) },
                enabled = model.canStopUpdate,
                onClick = { model.stopUpdate(); close() },
            )
        }
        MenuAnchor(L10n.t("menu.help")) { close ->
            DropdownMenuItem(
                text = { Text(L10n.t("menu.help"), style = Type.body) },
                onClick = { model.goRoute(AppModel.Route.SETTINGS); DocsNav.open(DocKind.HELP); close() },
            )
            HorizontalDivider(color = Palette.Stroke)
            DropdownMenuItem(
                text = { Text(L10n.t("menu.github"), style = Type.body) },
                onClick = { browse("https://github.com/asdshuaishuai/deepDolphin"); close() },
            )
            DropdownMenuItem(
                text = { Text(L10n.t("menu.engine"), style = Type.body) },
                onClick = { browse("https://github.com/asdshuaishuai/moongit"); close() },
            )
        }
        Spacer(Modifier.weight(1f))
        // 常驻刷新：mac 在原生工具栏，每一页都在；CMP 原来只有仪表盘 hero 里有
        HelpTooltip(L10n.t("toolbar.refresh.help")) {
            FluentButton(L10n.t("toolbar.refresh"), onClick = { model.refreshAll() }, icon = FluentIcon.ArrowSync)
        }
    }
}

/** 菜单锚点：文字按钮 + 下拉（Fluent 菜单条形态：无边框、hover 由底色呈现）。 */
@Composable
private fun MenuAnchor(
    label: String,
    content: @Composable (close: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    // 悬停提亮、按下走按下面（原来是裸 clickable：没有悬停，按下是一圈 Material 波纹）
    val interaction = remember { MutableInteractionSource() }
    Box {
        Text(
            label,
            style = Type.body,
            color = Palette.TextPrimary,
            modifier = Modifier
                .subtleLayer(interaction, radius = Radius.control)
                .clickable(interactionSource = interaction, indication = null) { open = true }
                .padding(horizontal = Space.md, vertical = 4.dp),
        )
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = Palette.Popover,
        ) {
            content { open = false }
        }
    }
}

/** 打开系统浏览器（帮助菜单的仓库入口）。 */
private fun browse(url: String) {
    runCatching {
        java.awt.Desktop.getDesktop().browse(java.net.URI(url))
    }.onFailure {
        // 无桌面环境的兜底：如实输出到控制台（GUI 无处弹，不静默吞）
        println("open url failed: $url (${it.message})")
    }
}
