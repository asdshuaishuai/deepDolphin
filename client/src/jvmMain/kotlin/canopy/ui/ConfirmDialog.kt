// ConfirmDialog.kt —— 窗口级确认框（破坏动作的唯一红门）+ 模态遮罩。
//
// 【为什么从里程碑页里搬出来】原来的 ConfirmDialog 是页面里的一个盒子：遮罩只盖得住内容区，
// 侧栏、工作条、菜单条照样能点——「确认删除」开着的时候还能顺手点一次「深更新」；
// 注释写着「Esc 关闭」，代码里并没有任何 Esc 处理。现在请求挂在 AppModel 上、由 App 根渲染：
//   · 遮罩盖**整窗**（菜单条 + 侧栏 + 内容区），任何弹层在时都盖；
//   · 弹窗是模态窗口：主窗口收不到输入，Esc 走 Dialog 自带的 onDismissRequest，关掉后焦点回到原处；
//   · 进出场走 Interactions.kt 的弹层动效（淡入上浮 / 淡出下沉，退场播完才撤窗口）。
// 请求自带回调，回答只走 resolveConfirm——「确认 = 先清请求再执行」，回调里再弹新的确认不会被误清。
// 文案与「哪句话配哪个键」只有 askMilestoneConfirm 一处：里程碑页与详情页的里程碑卡都从它进。

package canopy.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import canopy.ui.standardTween
import canopy.ui.quickTween

/** 一次确认请求：标题 / 正文 / 确认键文案 + 确认后的动作。 */
data class ConfirmRequest(
    val title: String,
    val body: String,
    val confirmLabel: String,
    val onConfirm: () -> Unit,
)

/**
 * 里程碑的破坏动作（放弃 / 删除）先过确认：引擎不留备份。
 * 文案、键、对应的引擎动作只有这一处（原先里程碑页与详情页的里程碑卡各拼一套）。
 */
internal fun AppModel.askMilestoneConfirm(drop: Boolean, project: String, name: String) {
    askConfirm(
        ConfirmRequest(
            title = L10n.t(if (drop) "cmp.ms.confirmDrop" else "cmp.ms.confirmDelete"),
            body = if (drop) L10n.t("cmp.ms.confirmDropBody", name, project) else L10n.t("cmp.ms.confirmDeleteBody", name, project),
            confirmLabel = L10n.t(if (drop) "ms.action.drop" else "ms.row.delete"),
        ) {
            if (drop) milestoneAction(project, name, "drop") else milestoneRemove(project, name)
        },
    )
}

/** 从项目列表移除仓库：只删注册项，不删磁盘文件；仍走窗口级确认红门。 */
internal fun AppModel.askRemoveProjectConfirm(name: String) {
    askConfirm(
        ConfirmRequest(
            title = L10n.t("cmp.repo.confirmRemove"),
            body = L10n.t("cmp.repo.confirmRemoveBody", name),
            confirmLabel = L10n.t("cmp.repo.remove"),
        ) { removeProject(name) },
    )
}

/** 确认框宿主（App 根）：有请求就弹，Esc / 取消 = 不执行，确认键 = 执行请求自带的动作。 */
@Composable
fun ConfirmHost(model: AppModel) {
    val request by model.confirm.collectAsState()
    val shown = retainLast(request)
    SheetPresence(present = request != null, onDismissRequest = { model.resolveConfirm(false) }) { motion ->
        SheetSurface(Modifier.width(460.dp), motion) {
            val req = shown ?: return@SheetSurface
            Text(req.title, style = Type.section)
            Spacer(Modifier.height(Space.sm))
            Text(req.body, style = Type.body.copy(color = Palette.TextSecondary))
            Spacer(Modifier.height(Space.lg))
            // 破坏动作红门的键盘可达性：确认键初始持焦——键盘用户进弹窗就能 Enter 确认 / Tab 取消，不必摸鼠标。
            // 两个键都是 FluentButton（悬停 / 按下 / 焦点环与全应用同一套层反馈；原先是两枚裸文字）。
            val confirmFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { confirmFocus.requestFocus() }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), modifier = Modifier.align(Alignment.End)) {
                FluentButton(text = L10n.t("common.cancel"), onClick = { model.resolveConfirm(false) })
                FluentButton(
                    text = req.confirmLabel,
                    onClick = { model.resolveConfirm(true) },
                    container = Palette.Red,
                    modifier = Modifier.focusRequester(confirmFocus),
                )
            }
        }
    }
}

/**
 * 模态遮罩（Fluent ContentDialog 的 smoke layer）：任一弹层 / 确认框在时盖住整窗，随开关淡入淡出——
 * 时间与弹层自身一致（进 200ms、退 120ms）。弹窗本身是独立窗口，坐在遮罩之上；
 * 主窗口的输入由弹窗的模态性挡住，遮罩只负责把「底下这层现在不可点」画出来。
 */
@Composable
fun SheetScrim(model: AppModel) {
    val scan by model.scanSheet.collectAsState()
    val agent by model.agentOpen.collectAsState()
    val bulk by model.pendingBulk.collectAsState()
    val report by model.bulkReport.collectAsState()
    val commit by model.commitSheet.collectAsState()
    val confirm by model.confirm.collectAsState()
    val aiLog by model.aiLogOpen.collectAsState()
    val anyOpen = scan != null || agent || bulk != null || report != null || commit != null || confirm != null || aiLog
    // 遮罩也是场景内叠加层：图谱页的 WebView 得让位，否则遮罩只压暗了 WebView 以外的区域（见 SceneOverlays）
    OverlayOpen(anyOpen)
    AnimatedVisibility(
        visible = anyOpen,
        enter = fadeIn(standardTween()),
        exit = fadeOut(quickTween()),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(Modifier.fillMaxSize().background(Palette.Scrim))
    }
}
