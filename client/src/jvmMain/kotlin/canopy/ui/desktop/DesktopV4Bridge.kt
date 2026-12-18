// DesktopV4Bridge.kt —— 全局快捷键 / 菜单命令到 v0.4 桌面外壳的桥（AWT 事件线程 → Compose 主线程）。
//
// AWT 的 AppShortcuts 在窗口层接管 Ctrl 组合；v0.4 外壳有自己的视图状态（综合预览 / 里程碑 / 任务画布 /
// 跟仓库走的图谱页 / 偏好模态），旧 runShortcut 直接改 AppModel.route 不会驱动新外壳。这里只转交
// 导航型动作与偏好请求；刷新 / 深浅更新 / 停止 / 搜索聚焦仍走 model.runShortcut（同一范围与确认逻辑）。
// active 仅在 DesktopV4App 已组合时置真，避免影响旧外壳的测试/兼容路径。

package canopy.ui.desktop

import canopy.ui.ShortcutMap
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

object DesktopBridge {
    @Volatile
    var active: Boolean = false

    private val _commands = MutableSharedFlow<ShortcutMap.Action>(extraBufferCapacity = 8)
    val commands: SharedFlow<ShortcutMap.Action> = _commands.asSharedFlow()

    private val _prefsRequests = MutableStateFlow<PrefsTab?>(null)
    val prefsRequests: StateFlow<PrefsTab?> = _prefsRequests.asStateFlow()

    private val _paletteRequests = MutableStateFlow(false)
    val paletteRequests: StateFlow<Boolean> = _paletteRequests.asStateFlow()

    fun isNavigation(action: ShortcutMap.Action): Boolean = when (action) {
        ShortcutMap.Action.DASHBOARD,
        ShortcutMap.Action.BOARD,
        ShortcutMap.Action.MILESTONES,
        ShortcutMap.Action.CONFIDENCE,
        ShortcutMap.Action.PATCHCHECK,
        ShortcutMap.Action.CURRENT_PROJECT -> true
        else -> false
    }

    fun emit(action: ShortcutMap.Action) {
        _commands.tryEmit(action)
    }

    fun requestPrefs(tab: PrefsTab) {
        _prefsRequests.value = tab
    }

    fun consumePrefs() {
        _prefsRequests.value = null
    }

    fun requestPalette() {
        _paletteRequests.value = true
    }

    fun consumePalette() {
        _paletteRequests.value = false
    }
}
