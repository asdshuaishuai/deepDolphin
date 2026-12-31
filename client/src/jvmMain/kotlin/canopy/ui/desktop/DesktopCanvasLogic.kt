// DesktopCanvasLogic.kt —— v0.5 画布重构的零依赖判定层（布局 / 连线 / 操作记录 / 执行记录 / 文档同步 / Git Tree）。
//
// 【为什么单独一层】新画布的坐标、筛选计数、连线拐点、Git 图泳道与文档同步状态全是“看起来对但算错了
// 也不会崩”的东西。全部抽成纯函数，DesktopCanvasLogicTest 直接测；Composable 只读结果渲染。
// 【数据纪律】只聚合引擎已披露的事实：缺字段写「?」/空态，不合成提交哈希、步骤比例或文档正文；
// Git Tree 的父子关系只来自 `git log --json`，引擎不支持时如实说明，不拿分支头伪造树线。

package canopy.ui.desktop

import androidx.compose.ui.geometry.Offset
import canopy.agent.PendingPermission
import canopy.ai.AiEventKind
import canopy.ai.AiLogEntry
import canopy.ai.AiOperationKind
import canopy.ai.AiOperationStatus
import canopy.engine.Branch
import canopy.engine.DocChange
import canopy.engine.DocsPayload
import canopy.engine.GitLogCommit
import canopy.engine.GitLogPayload
import canopy.engine.JournalEntryRecord
import canopy.engine.Project
import canopy.engine.UpdateReceipt
import canopy.ui.L10n
import canopy.ui.Liveness
import canopy.ui.livenessOf
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// ══════════════════ 场景几何 ══════════════════

/**
 * 留白纪律（用户 2026-12-31：上一轮按 12dp 做完仍嫌贴边）：「三个单位」是本仓间距刻度的 8dp 网格，三个单位 = **24dp**。
 * - 外框 [CANVAS_FRAME_INSET] = 卡片 / 面板 / 画板的边框到其中文字的布局距离；
 * - 内框 [CANVAS_INNER_INSET] = 卡内带边框或底色的行 / 格子 / 信息盒到其中文字；
 * - 胶囊 / 标签 / 按钮自带 1–4dp 内边距是它的形，不在这条纪律里。
 * 判据 `DesktopCanvasUiTest.textKeepsItsDistanceFromEdges` 在真实组件树上逐个文字量（容器靠 D4Edge 标记），
 * 不再逐卡挑节点钉——上一轮只钉了六处，漏掉的照样贴边。
 */
const val CANVAS_FRAME_INSET = 24f
const val CANVAS_INNER_INSET = 12f

const val CANVAS_CHILD_W = 340f
const val CANVAS_WIRE_GAP = 26f
const val CANVAS_PANEL_GAP = 16f
const val CANVAS_OPEN_TOP = 32f
const val CANVAS_OPEN_W = CANVAS_W + CANVAS_WIRE_GAP + CANVAS_CHILD_W
const val CANVAS_OPEN_H = CANVAS_OPEN_TOP + CANVAS_H + 8f
/** 子组件左端口距顶部的锚点高度 = 面板头部标题行的中线：外框留白 24 + 来源行 17 + 间距 2 + 标题行（14sp）20 的一半。 */
const val CANVAS_CHILD_ANCHOR_Y = 53f
/** 用户拖拽调尺寸的钳制范围：再小内容没法读（面板外框留白 24×2 之后内宽 256），再大场景失去比例感。 */
const val CANVAS_CHILD_MIN_W = 304f
const val CANVAS_CHILD_MIN_H = 380f
const val CANVAS_CHILD_MAX_W = 1200f
const val CANVAS_CHILD_MAX_H = 1600f
/** 文档同步面板的默认尺寸：文档类内容按「最大适配」开——表格要整幅看得见，默认就比标准面板宽一截。 */
const val CANVAS_DOC_CHILD_W = 584f
const val CANVAS_DOC_CHILD_H = CANVAS_H + 100f
const val SCENE_MIN_SCALE = 0.25f
const val SCENE_MAX_SCALE = 1.6f
/**
 * 「适配」的可读下限。适配的本意是「把场景收进视口」，但面板一多它就会把整张画布缩到 60%：
 * 12sp 的字只剩 7px，用户看什么都是糊的（实拍反馈）。现在适配最多缩到 0.8，再放不下就靠平移——
 * 开/点面板会自动定位过去（scenePanToShowRect），要细看就放大（sceneGeometryForRect）。
 * 手动缩放（滚轮 / 加减号）不受这条限制：那是用户自己的选择。
 */
const val SCENE_READABLE_MIN_SCALE = 0.85f
/** 主画板在「最大化」状态下的键（面板键形如 doc:x / op:x，不会撞）。 */
const val CANVAS_BOARD_KEY = "board"
/** 最大化 / 定位时给视口四周留的边距（dp）。 */
const val CANVAS_STAGE_MARGIN_DP = 16f
/**
 * 根画板也可以由用户拖拽调尺寸（右缘 / 底缘 / 角点，与子面板同一套手柄）。画板内部是固定
 * 992×820 的三列构图，这里只做**等比**缩放、不拉伸：宽高锁定 CANVAS_W:CANVAS_H，拖任意一边都按同一比例走
 * （拉伸会让文字变形，按任意尺寸重排则等于重新设计整块看板）。下限 0.6 ≈ 595×492，再小 12sp 的
 * 文字读不了；上限 2 ≈ 1984×1640，再大场景失去比例感。
 */
const val CANVAS_SHEET_MIN_SCALE = 0.6f
const val CANVAS_SHEET_MAX_SCALE = 2f
fun canvasSheetScaleClamp(scale: Float): Float = scale.coerceIn(CANVAS_SHEET_MIN_SCALE, CANVAS_SHEET_MAX_SCALE)

/**
 * 拖拽手柄报回的是「起点跨度 + 累计增量」的宽高（场景 dp），画板却只能等比走：
 * 哪个方向相对位移大就按哪个方向定倍率——拖右缘只有宽在变、拖底缘只有高在变、拖角点取更明显的那边，
 * 另一边由 CANVAS_W:CANVAS_H 锁死。current 是拖拽起点的倍率（钳制后）。
 */
fun canvasSheetScaleFromDrag(width: Float, height: Float, current: Float): Float {
    val s0 = canvasSheetScaleClamp(current)
    val dW = abs(width - CANVAS_W * s0) / CANVAS_W
    val dH = abs(height - CANVAS_H * s0) / CANVAS_H
    return canvasSheetScaleClamp(if (dW >= dH) width / CANVAS_W else height / CANVAS_H)
}

/**
 * 面板跨度（场景坐标）：width/height 都由用户拖拽或类型默认值决定；
 * 默认值 = 标准面板 340×820（与画板同高），文档面板 = 584×920（最大适配：比画板高一截）。
 */
data class CanvasPanelSpan(val width: Float = CANVAS_CHILD_W, val height: Float = CANVAS_H)

fun canvasPanelSizeClamp(width: Float, height: Float): Pair<Float, Float> =
    width.coerceIn(CANVAS_CHILD_MIN_W, CANVAS_CHILD_MAX_W) to height.coerceIn(CANVAS_CHILD_MIN_H, CANVAS_CHILD_MAX_H)

fun canvasPanelDefaultSize(isDoc: Boolean): CanvasPanelSpan =
    if (isDoc) CanvasPanelSpan(CANVAS_DOC_CHILD_W, CANVAS_DOC_CHILD_H) else CanvasPanelSpan()

/**
 * 画布场景：关闭面板时世界 = 根画板（默认 992×820，用户拖拽后按 [CanvasScene.sheetScale] 等比放大）；
 * 展开任意数量面板时根画板停在左、右侧按序并排 N 个子组件（面板间距 16，宽度/高度可由用户拖拽
 * 调整，场景随内容增长）。
 */
data class CanvasScene(val sheet: CanvasRect, val children: List<CanvasRect>, val width: Float, val height: Float) {
    val child: CanvasRect? get() = children.firstOrNull()
    /** 根画板的等比缩放（画板局部 992×820 坐标 → 场景坐标的倍率）。 */
    val sheetScale: Float get() = sheet.w / CANVAS_W
}

fun canvasScene(
    panelCount: Int,
    panelSpans: List<CanvasPanelSpan> = emptyList(),
    sheetScale: Float = 1f,
): CanvasScene {
    val n = panelCount.coerceAtLeast(0)
    val s = canvasSheetScaleClamp(sheetScale)
    val sheetW = CANVAS_W * s
    val sheetH = CANVAS_H * s
    if (n == 0) return CanvasScene(CanvasRect(0f, 0f, sheetW, sheetH), emptyList(), sheetW, sheetH)
    val firstX = sheetW + CANVAS_WIRE_GAP
    var cursor = firstX
    val children = List(n) { i ->
        val span = panelSpans.getOrNull(i) ?: CanvasPanelSpan()
        val (w, h) = canvasPanelSizeClamp(span.width, span.height)
        val rect = CanvasRect(cursor, CANVAS_OPEN_TOP, w, h)
        cursor += w + CANVAS_PANEL_GAP
        rect
    }
    val width = cursor - CANVAS_PANEL_GAP
    val height = CANVAS_OPEN_TOP + max(sheetH, children.maxOf { it.h }) + 8f
    return CanvasScene(CanvasRect(0f, CANVAS_OPEN_TOP, sheetW, sheetH), children, width, height)
}

fun canvasScene(childOpen: Boolean): CanvasScene = canvasScene(if (childOpen) 1 else 0)

private fun fitScaleFor(viewportW: Float, viewportH: Float, contentW: Float, contentH: Float, padding: Float): Float {
    if (viewportW <= 0f || viewportH <= 0f) return 1f
    val raw = min(viewportW / contentW, viewportH / contentH) * padding
    // 下限是可读下限而不是 SCENE_MIN_SCALE：适配不许把画布缩到看不清，放不下交给平移
    return raw.coerceIn(SCENE_READABLE_MIN_SCALE, 1.15f)
}

/**
 * 把场景里的一个矩形「定位」到视口里所需的 pan（经 clampPan 钳制）。
 * 矩形在缩放后放得下就居中；放不下就让它带着边距贴住左上角（读文档从左上开始，比居中裁掉开头强）。
 * 调用方拿到 Offset 直接写 panState 即可，缩放不动——定位只平移，不偷偷改倍率。
 *
 * context（通常是主画板）：面板和它一起放得下时，定位的是「画板 + 面板」这一整段——用户点完主画板上的元素，
 * 画板还在眼前，可以接着点下一个；放不下（中间隔着别的面板）才只定位面板本身。
 */
fun scenePanToShowRect(
    viewportW: Float,
    viewportH: Float,
    scale: Float,
    sceneWidth: Float,
    sceneHeight: Float,
    rect: CanvasRect,
    marginPx: Float = 0f,
    context: CanvasRect? = null,
): Offset {
    val vw = viewportW.coerceAtLeast(1f)
    val vh = viewportH.coerceAtLeast(1f)
    val contentW = sceneWidth * scale
    val contentH = sceneHeight * scale
    val centeredX = (vw - contentW) / 2f
    val centeredY = (vh - contentH) / 2f
    var target = rect
    if (context != null) {
        val union = context union rect
        if (union.w * scale + marginPx * 2f <= vw && union.h * scale + marginPx * 2f <= vh) target = union
    }
    // 期望的屏幕落点：矩形左上角在视口里的位置
    val shownW = target.w * scale
    val shownH = target.h * scale
    val wantLeft = if (shownW + marginPx * 2f <= vw) { (vw - shownW) / 2f } else { marginPx }
    val wantTop = if (shownH + marginPx * 2f <= vh) { (vh - shownH) / 2f } else { marginPx }
    // 场景原点要落到哪：wantLeft - 矩形在场景里的位置 × scale
    val originX = wantLeft - target.x * scale
    val originY = wantTop - target.y * scale
    val (dx, dy) = clampPan(originX, originY, contentW, contentH, vw, vh)
    return Offset(dx - centeredX, dy - centeredY)
}

/**
 * 让一个矩形（连同 margin）铺满视口的几何：主画板「最大化」用。
 * 倍率 = 放得下的最大值再封顶 maxScale（画板是固定构图，放太大只是把字放大）；
 * 平移让矩形居中。面板的最大化不走这里——面板是重排铺满，不是缩放铺满。
 */
fun sceneGeometryForRect(
    viewportW: Float,
    viewportH: Float,
    rect: CanvasRect,
    marginPx: Float,
    maxScale: Float,
): CanvasGeometry {
    val vw = viewportW.coerceAtLeast(1f)
    val vh = viewportH.coerceAtLeast(1f)
    val s = min((vw - marginPx * 2f) / rect.w, (vh - marginPx * 2f) / rect.h).coerceIn(SCENE_MIN_SCALE, maxScale)
    val offsetX = (vw - rect.w * s) / 2f - rect.x * s
    val offsetY = (vh - rect.h * s) / 2f - rect.y * s
    return CanvasGeometry(s, offsetX, offsetY, offsetX, offsetY, rect.w * s, rect.h * s)
}

/** 有效缩放（只依赖视口/zoom/面板跨度，不含 pan；供工具条百分比在独立重组域里读）。 */
fun sceneScale(
    viewportW: Float,
    viewportH: Float,
    zoomFactor: Float,
    panelCount: Int,
    panelSpans: List<CanvasPanelSpan> = emptyList(),
    sheetScale: Float = 1f,
): Float {
    val scene = canvasScene(panelCount, panelSpans, sheetScale)
    val base = fitScaleFor(viewportW, viewportH, scene.width, scene.height, 0.895f)
    return (base * zoomFactor).coerceIn(SCENE_MIN_SCALE, SCENE_MAX_SCALE)
}

/** 场景几何：按内容尺寸（992×820 或展开 N 面板宽度/高度）适配并限幅；缩放/平移语义与旧 canvasGeometry 相同。 */
fun sceneGeometry(
    viewportW: Float,
    viewportH: Float,
    zoomFactor: Float,
    panX: Float,
    panY: Float,
    panelCount: Int,
    panelSpans: List<CanvasPanelSpan> = emptyList(),
    sheetScale: Float = 1f,
): CanvasGeometry {
    val scene = canvasScene(panelCount, panelSpans, sheetScale)
    val scale = sceneScale(viewportW, viewportH, zoomFactor, panelCount, panelSpans, sheetScale)
    val contentW = scene.width * scale
    val contentH = scene.height * scale
    val centeredX = (viewportW - contentW) / 2f
    val centeredY = (viewportH - contentH) / 2f
    val (dx, dy) = clampPan(
        centeredX + panX, centeredY + panY,
        contentW, contentH, viewportW.coerceAtLeast(1f), viewportH.coerceAtLeast(1f),
    )
    return CanvasGeometry(scale, dx, dy, centeredX, centeredY, contentW, contentH)
}

fun sceneGeometry(
    viewportW: Float,
    viewportH: Float,
    zoomFactor: Float,
    panX: Float,
    panY: Float,
    childOpen: Boolean,
): CanvasGeometry = sceneGeometry(viewportW, viewportH, zoomFactor, panX, panY, if (childOpen) 1 else 0)

/**
 * 绝对缩放下的场景几何。拖拽调面板尺寸时必须用这一支：若继续走「按内容适配」的 sceneScale，
 * 面板每变大一点、适配比例就变小一点，屏幕上面板尺寸几乎不变——只剩原地颤动。
 * 锁定绝对缩放后面板屏幕尺寸 = 跨度 × scale，跟鼠标 1:1 变化。
 */
fun sceneGeometryAtScale(
    viewportW: Float,
    viewportH: Float,
    scale: Float,
    panX: Float,
    panY: Float,
    panelCount: Int,
    panelSpans: List<CanvasPanelSpan> = emptyList(),
    sheetScale: Float = 1f,
): CanvasGeometry {
    val scene = canvasScene(panelCount, panelSpans, sheetScale)
    val s = scale.coerceIn(SCENE_MIN_SCALE, SCENE_MAX_SCALE)
    val contentW = scene.width * s
    val contentH = scene.height * s
    val centeredX = (viewportW - contentW) / 2f
    val centeredY = (viewportH - contentH) / 2f
    val (dx, dy) = clampPan(
        centeredX + panX, centeredY + panY,
        contentW, contentH, viewportW.coerceAtLeast(1f), viewportH.coerceAtLeast(1f),
    )
    return CanvasGeometry(s, dx, dy, centeredX, centeredY, contentW, contentH)
}

/**
 * 让场景左上角落在 (offsetX, offsetY) 所需的 pan（经 clampPan 钳制）。
 * 拖拽调尺寸时用它把画板左上角钉在起拖位置：面板只朝右/下长，不随场景变宽被重新居中带走。
 */
fun scenePanForOffset(
    viewportW: Float,
    viewportH: Float,
    scale: Float,
    offsetX: Float,
    offsetY: Float,
    panelCount: Int,
    panelSpans: List<CanvasPanelSpan> = emptyList(),
    sheetScale: Float = 1f,
): Offset {
    val g = sceneGeometryAtScale(viewportW, viewportH, scale, 0f, 0f, panelCount, panelSpans, sheetScale)
    val scene = canvasScene(panelCount, panelSpans, sheetScale)
    val (dx, dy) = clampPan(
        offsetX, offsetY,
        scene.width * g.scale, scene.height * g.scale,
        viewportW.coerceAtLeast(1f), viewportH.coerceAtLeast(1f),
    )
    return Offset(dx - g.centeredX, dy - g.centeredY)
}

/** 绝对缩放下以指针为锚点缩放：返回新的绝对缩放与 pan。 */
fun sceneZoomAtScale(
    viewportW: Float,
    viewportH: Float,
    scale: Float,
    panX: Float,
    panY: Float,
    factor: Float,
    anchor: Offset,
    panelCount: Int,
    panelSpans: List<CanvasPanelSpan> = emptyList(),
    sheetScale: Float = 1f,
): Pair<Float, Offset> {
    val old = sceneGeometryAtScale(viewportW, viewportH, scale, panX, panY, panelCount, panelSpans, sheetScale)
    val newScale = (scale * factor).coerceIn(SCENE_MIN_SCALE, SCENE_MAX_SCALE)
    val scene = canvasScene(panelCount, panelSpans, sheetScale)
    val contentX = (anchor.x - old.offsetX) / old.scale
    val contentY = (anchor.y - old.offsetY) / old.scale
    val newCenteredX = (viewportW - scene.width * newScale) / 2f
    val newCenteredY = (viewportH - scene.height * newScale) / 2f
    val rawPanX = anchor.x - contentX * newScale - newCenteredX
    val rawPanY = anchor.y - contentY * newScale - newCenteredY
    val checked = sceneGeometryAtScale(viewportW, viewportH, newScale, rawPanX, rawPanY, panelCount, panelSpans, sheetScale)
    return checked.scale to Offset(checked.offsetX - checked.centeredX, checked.offsetY - checked.centeredY)
}

/** 以 anchor 为锚点缩放场景；与 zoomAtPoint 同款，只是内容尺寸随面板数量/跨度变化。 */
fun sceneZoomAtPoint(
    viewportW: Float,
    viewportH: Float,
    oldZoomFactor: Float,
    panX: Float,
    panY: Float,
    factor: Float,
    anchor: Offset,
    panelCount: Int,
    panelSpans: List<CanvasPanelSpan> = emptyList(),
    sheetScale: Float = 1f,
): Pair<Float, Offset> {
    val old = sceneGeometry(viewportW, viewportH, oldZoomFactor, panX, panY, panelCount, panelSpans, sheetScale)
    val newZoom = clampZoom(oldZoomFactor * factor)
    val scene = canvasScene(panelCount, panelSpans, sheetScale)
    val newScale = sceneScale(viewportW, viewportH, newZoom, panelCount, panelSpans, sheetScale)
    val contentX = (anchor.x - old.offsetX) / old.scale
    val contentY = (anchor.y - old.offsetY) / old.scale
    val newW = scene.width * newScale
    val newH = scene.height * newScale
    val newCenteredX = (viewportW - newW) / 2f
    val newCenteredY = (viewportH - newH) / 2f
    val rawPanX = anchor.x - contentX * newScale - newCenteredX
    val rawPanY = anchor.y - contentY * newScale - newCenteredY
    val checked = sceneGeometry(viewportW, viewportH, newZoom, rawPanX, rawPanY, panelCount, panelSpans, sheetScale)
    return newZoom to Offset(checked.offsetX - newCenteredX, checked.offsetY - newCenteredY)
}

fun sceneZoomAtPoint(
    viewportW: Float,
    viewportH: Float,
    oldZoomFactor: Float,
    panX: Float,
    panY: Float,
    factor: Float,
    anchor: Offset,
    childOpen: Boolean,
): Pair<Float, Offset> = sceneZoomAtPoint(viewportW, viewportH, oldZoomFactor, panX, panY, factor, anchor, if (childOpen) 1 else 0)

// ══════════════════ 画布内固定控件的几何（连线源 / 操作行槽位）══════════════════
// 这些数值与 DesktopV4Canvas 的布局一一对应；改视图内边距时必须同步改这里并由判据守住。

private const val OPS_PAD_X = CANVAS_FRAME_INSET
private const val OPS_PAD_TOP = CANVAS_FRAME_INSET
private const val OPS_PAD_BOTTOM = CANVAS_FRAME_INSET
private const val OPS_HEAD_H = 40f
private const val OPS_FILTER_TOP = 4f
private const val OPS_FILTER_H = 22f
private const val OPS_HEAD_MB = 8f
/**
 * 操作行 60 = 上 13 + 两行文字 34 + 下 13。12sp 的字在这套字体里实际排出来 17dp 高（行高写 15 压不过字体自然行高），
 * 两行 34 + 内框留白 12×2 = 58，取 4 的倍数 60——按标称行高算出来的 54 落到真实只剩 10dp。
 */
const val OPS_ROW_H = 60f
private const val OPS_ROW_GAP = 4f
const val OPS_ROWS_START = OPS_PAD_TOP + OPS_HEAD_H + OPS_FILTER_TOP + OPS_FILTER_H + OPS_HEAD_MB
/** Git 小栏目 92 = 描边 1 + 上 12 + 标题行 18 + 间距 2 + 两行提交 44 + 下 14 + 描边 1（内框留白 12 起）。 */
const val GIT_MINI_H = 92f
/** 小栏目标题行 18 = 文字实际 17。 */
const val GIT_MINI_HEAD_H = 18f
const val GIT_LATEST_ROW_H = 22f
/** 底栏 40：文字（15 高）上下各 12.5——到 Git 小栏目底边、到卡片底边（再加外框 24）都够。 */
const val OPS_FOOT_H = 40f
const val OPS_FOOT_GAP = 4f
/** 操作行区与 Git 小栏目之间的间距。 */
const val OPS_ROWS_BOTTOM_GAP = 4f
/** 画板高度给到正好放下 7 行操作：行区 = 7 × 60 + 6 × 4 = 444。 */
const val OPS_VISIBLE_ROWS = 7
/** 文档堆里的文档行高 44 = 上 13.5 + 文字 17 + 下 13.5（内框留白 12 起，取 4 的倍数）。 */
const val DOC_ROW_H = 44f
/** 执行记录卡高 78 = 内框留白 12×2 + 标题行 18 + 说明 17(+1) + 底行 18（视图 AgentRunCard 同值）。 */
const val AGENT_CARD_H = 78f

fun opRowRect(layout: Map<CanvasObjectId, CanvasRect>, rowIndex: Int): CanvasRect {
    val ops = layout.getValue(CanvasObjectId.OPS)
    return CanvasRect(
        x = ops.x + OPS_PAD_X,
        y = ops.y + OPS_ROWS_START + rowIndex * (OPS_ROW_H + OPS_ROW_GAP),
        w = ops.w - OPS_PAD_X * 2,
        h = OPS_ROW_H,
    )
}

/** 操作记录底栏（左：条数，右：提示）：外框留白 24 + 底栏自身 40 高（文字居中）。 */
fun opsFooterRect(layout: Map<CanvasObjectId, CanvasRect>): CanvasRect {
    val ops = layout.getValue(CanvasObjectId.OPS)
    return CanvasRect(ops.x + OPS_PAD_X, ops.y + ops.h - OPS_PAD_BOTTOM - OPS_FOOT_H, ops.w - OPS_PAD_X * 2, OPS_FOOT_H)
}

fun gitPillRect(layout: Map<CanvasObjectId, CanvasRect>): CanvasRect {
    val ops = layout.getValue(CanvasObjectId.OPS)
    // 24 高的胶囊在 36 高的标题行里垂直居中（上下各 6）
    return CanvasRect(ops.x + ops.w - OPS_PAD_X - 176f, ops.y + OPS_PAD_TOP + 6f, 176f, 24f)
}

fun gitMiniRect(layout: Map<CanvasObjectId, CanvasRect>): CanvasRect {
    val ops = layout.getValue(CanvasObjectId.OPS)
    return CanvasRect(
        x = ops.x + OPS_PAD_X,
        y = ops.y + ops.h - OPS_PAD_BOTTOM - OPS_FOOT_H - OPS_FOOT_GAP - GIT_MINI_H,
        w = ops.w - OPS_PAD_X * 2,
        h = GIT_MINI_H,
    )
}

fun gitLatestRowRect(layout: Map<CanvasObjectId, CanvasRect>, index: Int): CanvasRect {
    val mini = gitMiniRect(layout)
    val top = mini.y + CANVAS_INNER_INSET + GIT_MINI_HEAD_H + 2f
    return CanvasRect(mini.x + CANVAS_INNER_INSET, top + index * GIT_LATEST_ROW_H, mini.w - CANVAS_INNER_INSET * 2f, GIT_LATEST_ROW_H)
}

fun agentCardRect(layout: Map<CanvasObjectId, CanvasRect>, index: Int): CanvasRect {
    val lane = layout.getValue(CanvasObjectId.AGENT_LANE)
    val top = lane.y + CANVAS_FRAME_INSET + 18f + 8f
    return CanvasRect(lane.x + CANVAS_FRAME_INSET, top + index * (AGENT_CARD_H + 8f), lane.w - CANVAS_FRAME_INSET * 2f, AGENT_CARD_H)
}

fun docRowRect(layout: Map<CanvasObjectId, CanvasRect>, index: Int): CanvasRect {
    val docs = layout.getValue(CanvasObjectId.DOCS)
    val top = docs.y + CANVAS_FRAME_INSET + 18f + 8f
    return CanvasRect(docs.x + CANVAS_FRAME_INSET, top + index * (DOC_ROW_H + 4f), docs.w - CANVAS_FRAME_INSET * 2f, DOC_ROW_H)
}

fun briefLinkRect(layout: Map<CanvasObjectId, CanvasRect>): CanvasRect {
    val brief = layout.getValue(CanvasObjectId.BRIEF)
    return CanvasRect(brief.x + CANVAS_FRAME_INSET, brief.y + brief.h - CANVAS_FRAME_INSET - 18f, brief.w - CANVAS_FRAME_INSET * 2f, 18f)
}

// ══════════════════ 关联连线路由 ══════════════════

enum class CanvasWireMode { DIRECT, ORTHO }
enum class CanvasSourceZone { LEFT, CENTER, RIGHT }

data class CanvasWire(val mode: CanvasWireMode, val zone: CanvasSourceZone, val points: List<Offset>) {
    val start: Offset get() = points.first()
    val end: Offset get() = points.last()
}

/** 来源在画板内的列：整列落在中列左侧（右缘 ≤ 左|中走廊 286）是左列；左缘 ≥ 右列左缘 688 是右列；其余是中间主面板。 */
fun canvasSourceZone(rectInSheet: CanvasRect): CanvasSourceZone {
    val layout = canvasLayout()
    val ops = layout.getValue(CanvasObjectId.OPS)
    val left = layout.getValue(CanvasObjectId.GRAPH_PORTAL)
    return when {
        rectInSheet.x >= layout.getValue(CanvasObjectId.PULSE).x -> CanvasSourceZone.RIGHT
        rectInSheet.x + rectInSheet.w <= (left.x + left.w + ops.x) / 2f -> CanvasSourceZone.LEFT
        else -> CanvasSourceZone.CENTER
    }
}

/**
 * 活动连线（场景坐标）：右列来源直接弧线连到子组件左端口；左/中列来源先横到列间走廊，
 * 沿画板上方留白（routeY = sheetTop - 12）走过，再沿子组件左侧边缘下到端口。
 * 规则与设计稿 prototype 的 drawConnectors 一致；只算点，绘制由视图完成。
 * 来源矩形与走廊位置都是画板局部 992×820 坐标，按 [sheetScale] 换算到场景坐标——
 * 用户把主画板拖大后，端口仍落在同一张卡片上。
 */
fun canvasWire(
    sourceInSheet: CanvasRect,
    zone: CanvasSourceZone,
    panelIndex: Int = 0,
    panelSpans: List<CanvasPanelSpan> = emptyList(),
    sheetScale: Float = 1f,
): CanvasWire {
    val scene = canvasScene(panelIndex + 1, panelSpans, sheetScale)
    val child = scene.children.getOrNull(panelIndex) ?: scene.children.lastOrNull() ?: error("展开态场景缺少子组件")
    val s = scene.sheetScale
    val sx = scene.sheet.x + (sourceInSheet.x + sourceInSheet.w) * s
    val sy = scene.sheet.y + (sourceInSheet.y + sourceInSheet.h / 2f) * s
    val tx = child.x
    val ty = child.y + CANVAS_CHILD_ANCHOR_Y
    if (zone == CanvasSourceZone.RIGHT) {
        return CanvasWire(CanvasWireMode.DIRECT, zone, listOf(Offset(sx, sy), Offset(tx, ty)))
    }
    // 走廊 = 列间空隙的中线：左 | 中 286，中 | 右 678（从 canvasLayout 推，不写死）
    val layout = canvasLayout()
    val left = layout.getValue(CanvasObjectId.GRAPH_PORTAL)
    val ops = layout.getValue(CanvasObjectId.OPS)
    val gutter = if (zone == CanvasSourceZone.LEFT) (left.x + left.w + ops.x) / 2f else (ops.x + ops.w + layout.getValue(CanvasObjectId.PULSE).x) / 2f
    val gutterX = scene.sheet.x + gutter * s
    val routeY = max(8f, scene.sheet.y - 12f)
    val xEdge = child.x - 12f
    return CanvasWire(
        CanvasWireMode.ORTHO,
        zone,
        listOf(
            Offset(sx, sy),
            Offset(gutterX, sy),
            Offset(gutterX, routeY),
            Offset(xEdge, routeY),
            Offset(xEdge, ty),
            Offset(tx, ty),
        ),
    )
}

/** 主画板常驻细线：操作记录 AI 行右缘 → 执行记录卡片左缘。返回在画板局部坐标系里的两点。 */
fun aiLinkEndpoints(rowIndex: Int, cardIndex: Int, layout: Map<CanvasObjectId, CanvasRect>): Pair<Offset, Offset> {
    val row = opRowRect(layout, rowIndex)
    val card = agentCardRect(layout, cardIndex)
    return Offset(row.x + row.w, row.y + row.h / 2f) to Offset(card.x, card.y + card.h / 2f)
}

// ══════════════════ 时间格式（只读展示）══════════════════

private val clockFmt = DateTimeFormatter.ofPattern("HH:mm")

/** ISO 时间 → 本地 HH:mm；解析不了返回「?」（不编 00:00）。 */
fun clockLabelIso(iso: String?, zone: ZoneId = ZoneId.systemDefault()): String {
    val raw = iso?.trim().orEmpty()
    if (raw.isEmpty()) return "?"
    val instant = runCatching { OffsetDateTime.parse(raw).toInstant() }
        .recoverCatching { Instant.parse(raw) }
        .getOrNull() ?: return "?"
    return clockFmt.format(instant.atZone(zone))
}

fun clockLabelEpoch(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    clockFmt.format(Instant.ofEpochMilli(ms).atZone(zone))

fun epochOfIso(iso: String?): Long? {
    val raw = iso?.trim().orEmpty()
    if (raw.isEmpty()) return null
    return runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
        .recoverCatching { Instant.parse(raw).toEpochMilli() }
        .getOrNull()
}

// ══════════════════ 操作记录（本仓库全部操作 · 时间倒序）══════════════════

enum class CanvasOpKind { UPDATE, DOC, GIT, AI }
enum class CanvasOpTone { DONE, WAITING, RUNNING, FAILED, NEUTRAL }
enum class CanvasOpTarget { DETAIL, AGENT, GIT }
enum class CanvasOpFilter { ALL, AI, UPDATE, GIT, DOC }

data class CanvasDetailField(val key: String, val value: String)

data class CanvasOpRow(
    val id: String,
    val kind: CanvasOpKind,
    val title: String,
    val actor: String,
    val summary: String,
    val time: String,
    val status: String,
    val tone: CanvasOpTone,
    val target: CanvasOpTarget,
    val aiRunId: String? = null,
    val docFile: String? = null,
    val commitHash: String? = null,
    val detail: List<CanvasDetailField> = emptyList(),
    val note: String = "",
    val sortKey: Long = 0L,
    /** 失败了可以怎么重试（null = 没有可重放的命令：成功的行、或不是我们自己发起的操作）。 */
    val retry: CanvasRetry? = null,
)

/** 视图侧把 AppModel.GitFeedback 映射成纯模型，避免纯函数依赖 AppModel 内嵌类型。 */
data class CanvasGitFeedback(
    val op: String,
    val project: String,
    val ok: Boolean,
    val text: String,
    val message: String? = null,
    val at: Long = System.currentTimeMillis(),
    val paths: List<String> = emptyList(),
)

// ── 失败态的重试区（用户 2026-12-31：「git 操作失败了，可以给一个重试区间，毕竟很多时候是真的网络不好」）──

/** 失败了可以怎么重试：更新按深 / 浅重跑；git 操作按同一个 op（commit 连信息与勾选集）重放。 */
sealed class CanvasRetry {
    data class Update(val deep: Boolean) : CanvasRetry()
    data class Git(val op: String) : CanvasRetry()
}

fun canvasRetryLabel(r: CanvasRetry): String = when (r) {
    is CanvasRetry.Update -> L10n.t(if (r.deep) "cmp.d4.canvas.retry.deepUpdate" else "cmp.d4.canvas.retry.shallowUpdate")
    is CanvasRetry.Git -> L10n.t("cmp.d4.canvas.retry.gitOp", gitOpWord(r.op))
}

/** 操作详情子组件该显示哪一行：按 id 精确命中；从回执行点开的详情在原行不在时跟着最新一份回执（重试会换一份新回执）。 */
fun resolveDetailRow(rows: List<CanvasOpRow>, opId: String?): CanvasOpRow? =
    rows.firstOrNull { it.id == opId }
        ?: rows.firstOrNull { it.kind == CanvasOpKind.UPDATE && it.id.startsWith("receipt-") }?.takeIf { opId?.startsWith("receipt-") == true }

/** git 操作的本地化动词（与 Git 面板的操作行同一套词表）；词表里没有的 op 原样显示。 */
fun gitOpWord(op: String): String {
    val key = "gitop.$op"
    val w = L10n.t(key)
    return if (w == key) op else w
}

/** 更新回执 ok=false 的原因：引擎把它写在 pull.output；没写就说没写，不编。 */
fun updateFailureReason(r: UpdateReceipt): String =
    r.pull?.output?.takeIf { it.isNotBlank() } ?: L10n.t("cmp.update.failedNoReason")

/** 日志行里的用时：不到 1 秒写毫秒，到秒就写秒（一位小数）。 */
fun durationLabel(ms: Long): String = if (ms < 1000) "$ms ms" else "%.1f s".format(ms / 1000.0)

/** 深更新失败的执行记录可重跑（浅更新不产生 AI 执行记录，它的失败在回执行里）。 */
fun canvasRunRetry(kind: AiOperationKind?, status: AiOperationStatus?): CanvasRetry? =
    if (status == AiOperationStatus.FAILED && kind == AiOperationKind.DEEP_UPDATE) CanvasRetry.Update(deep = true) else null

/** git 操作回执的重试：成功的没有；提交没有信息可重放的（被客户端拦下的那种）也没有。 */
fun canvasGitRetry(fb: CanvasGitFeedback?): CanvasRetry? = when {
    fb == null || fb.ok -> null
    fb.op == "commit" && fb.message.isNullOrBlank() -> null
    else -> CanvasRetry.Git(fb.op)
}

private val networkSignatures = listOf(
    // git / curl 的英文原话（引擎原样带回）
    "could not resolve host", "failed to connect", "connection timed out", "connection was reset", "connection refused",
    "could not read from remote repository", "unable to access", "rpc failed", "early eof", "http2", "ssl", "tls",
    "temporary failure in name resolution", "operation timed out",
    // 本机 locale 下的中文原话
    "无法访问", "无法解析主机", "连接超时", "连接被重置", "连接被拒绝", "名称解析临时失败", "操作超时",
)

/** 失败文案像不像网络问题。只用来换提示语，不改变重试按钮本身——判断错了顶多一句话说得肯定了点。 */
fun failureLooksLikeNetwork(text: String): Boolean {
    val t = text.lowercase()
    return networkSignatures.any { it in t }
}

/** 重试提示语看的失败文案：最近的 ERROR 事件 + 结束消息——网络问题的原话可能在任一处（深更新把它写进结束消息）。 */
fun canvasFailureText(latestMessage: String, log: List<AiLogEntry>): String =
    (log.filter { it.event == AiEventKind.ERROR.name }.map { it.message } + latestMessage).filter { it.isNotBlank() }.joinToString("\n")

fun retryHint(failureText: String): String =
    L10n.t(if (failureLooksLikeNetwork(failureText)) "cmp.d4.canvas.retry.hintNetwork" else "cmp.d4.canvas.retry.hintPlain")

private fun opStatusDone(): String = L10n.t("cmp.d4.canvas.op.statusDone")
private fun opStatusWaiting(): String = L10n.t("cmp.d4.canvas.op.statusWaiting")
private fun opStatusRunning(): String = L10n.t("cmp.d4.canvas.op.statusRunning")
private fun opStatusFailed(): String = L10n.t("cmp.d4.canvas.op.statusFailed")

private fun journalModeWord(mode: String): String = when (mode) {
    "shallow" -> L10n.t("update.shallowWord")
    "deep" -> L10n.t("update.deepWord")
    "track" -> L10n.t("cmp.d4.canvas.op.trackWord")
    "manual" -> L10n.t("cmp.d4.canvas.op.manualWord")
    else -> mode.ifBlank { "?" }
}

private fun journalTitle(j: JournalEntryRecord): String {
    val branch = j.branch.ifBlank { "?" }
    return when (j.mode) {
        "shallow" -> L10n.t("cmp.d4.canvas.op.shallowTitle", branch)
        "deep" -> L10n.t("cmp.d4.canvas.op.deepTitle", branch)
        "track" -> L10n.t("cmp.d4.canvas.op.trackTitle", branch)
        "manual" -> L10n.t("cmp.d4.canvas.op.manualTitle", branch)
        else -> "${journalModeWord(j.mode)} · $branch"
    }
}

private fun journalSummary(j: JournalEntryRecord): String {
    val hl = j.highlights.firstOrNull { it.isNotBlank() }?.take(48)
    if (hl != null) return hl
    if (j.summary.isNotBlank()) return j.summary.take(64)
    val c = j.commitCount
    return when {
        c == null -> "?"
        c < 0 -> L10n.t("cmp.d4.canvas.op.commitsUnknown")
        else -> L10n.t("cmp.d4.canvas.op.commitsDelta", c)
    }
}

private fun updateReceiptMatches(r: UpdateReceipt, repoName: String, project: Project?): Boolean =
    r.project.isBlank() && r.projectId.isBlank() ||
        r.project == repoName ||
        (project != null && r.projectId.isNotBlank() && r.projectId == project.id)

fun updateReceiptFor(r: UpdateReceipt?, repoName: String, project: Project?): UpdateReceipt? {
    val receipt = r ?: return null
    return receipt.takeIf { updateReceiptMatches(it, repoName, project) }
}

/** 聚合本仓库的所有操作行为（更新 / 文档 / Git / AI），时间倒序；缺时间/缺字段如实写「?」。 */
fun canvasOperationRows(
    repoName: String,
    project: Project?,
    threads: List<ThreadSummary>,
    pending: PendingPermission?,
    lastUpdate: UpdateReceipt?,
    gitFeedback: CanvasGitFeedback?,
    now: Long = System.currentTimeMillis(),
): List<CanvasOpRow> {
    val out = ArrayList<CanvasOpRow>()
    val rulesActor = L10n.t("cmp.d4.canvas.op.actorRules")
    val gitActor = L10n.t("cmp.d4.canvas.op.actorGit")

    // ── AI 执行：同一 operationId 一条；等待权限挂到运行中的第一条线程（无线程则补一条合成记录）──
    val pendingThread = when {
        pending == null || threads.isEmpty() -> -1
        else -> threads.indexOfFirst { it.running }.takeIf { it >= 0 } ?: 0
    }
    threads.forEachIndexed { idx, t ->
        val waiting = pending != null && idx == pendingThread
        val tone = when {
            waiting -> CanvasOpTone.WAITING
            t.status == AiOperationStatus.RUNNING -> CanvasOpTone.RUNNING
            t.status == AiOperationStatus.SUCCEEDED -> CanvasOpTone.DONE
            t.status == AiOperationStatus.FAILED -> CanvasOpTone.FAILED
            else -> CanvasOpTone.NEUTRAL
        }
        val status = when {
            waiting -> opStatusWaiting()
            t.status == AiOperationStatus.RUNNING -> opStatusRunning()
            t.status == AiOperationStatus.SUCCEEDED -> opStatusDone()
            t.status == AiOperationStatus.FAILED -> opStatusFailed()
            t.status == AiOperationStatus.CANCELLED -> L10n.t("cmp.d4.canvas.op.statusCancelled")
            t.status == AiOperationStatus.DEGRADED -> L10n.t("cmp.d4.canvas.op.statusDegraded")
            else -> L10n.t("cmp.d4.canvas.op.statusNeutral")
        }
        val backend = t.backend?.takeIf { it.isNotBlank() } ?: L10n.t("cmp.d4.canvas.op.actorAgent")
        val summary = when {
            waiting && pending != null -> pending.toolTitle.ifBlank { L10n.t("cmp.d4.thread.requestWrite") }
            t.latestMessage.isNotBlank() -> t.latestMessage
            else -> L10n.t("cmp.d4.canvas.op.noMessage")
        }
        val detail = buildList {
            add(CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvBackend"), backend))
            add(CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvSession"), t.operationId))
            add(CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvState"), status))
            if (waiting && pending != null) {
                add(CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvPermission"), pending.toolTitle.ifBlank { "?" }))
            }
        }
        out += CanvasOpRow(
            id = "ai-${t.operationId}",
            kind = CanvasOpKind.AI,
            title = t.title,
            actor = "$backend · ACP",
            summary = summary,
            time = clockLabelEpoch(t.updatedAt),
            status = status,
            tone = tone,
            target = CanvasOpTarget.AGENT,
            aiRunId = t.operationId,
            detail = detail,
            note = L10n.t("cmp.d4.canvas.op.noteAi"),
            sortKey = t.updatedAt,
            retry = canvasRunRetry(t.kind, t.status),
        )
    }
    if (pending != null && pendingThread < 0) {
        val title = pending.toolTitle.ifBlank { L10n.t("cmp.d4.thread.requestWrite") }
        out += CanvasOpRow(
            id = "ai-pending",
            kind = CanvasOpKind.AI,
            title = title,
            actor = "${pending.agentName} · ACP",
            summary = L10n.t("cmp.d4.canvas.op.pendingSummary"),
            time = clockLabelEpoch(now),
            status = opStatusWaiting(),
            tone = CanvasOpTone.WAITING,
            target = CanvasOpTarget.AGENT,
            aiRunId = null,
            detail = listOf(
                CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvBackend"), pending.agentName),
                CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvSession"), pending.sessionId.ifBlank { "?" }),
                CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvPermission"), title),
            ),
            note = L10n.t("cmp.d4.canvas.op.noteAi"),
            sortKey = now + 1,
        )
    }

    // ── 进度日志 → 更新行；最新一条日志里的受管文档在有需要时补一行文档同步 ──
    val journal = project?.journal.orEmpty()
    val receipt = updateReceiptFor(lastUpdate, repoName, project)
    val receiptJournalId = receipt?.journalEntry?.id?.takeIf { it.isNotBlank() }
    journal.reversed().forEach { j ->
        val summary = journalSummary(j)
        val fields = buildList {
            add(CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvRepo"), repoName))
            add(CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvBranch"), j.branch.ifBlank { "?" }))
            add(CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvAction"), journalModeWord(j.mode)))
            add(CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvResult"), summary))
            val c = j.commitCount
            if (c != null) add(CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvCommits"),
                if (c < 0) "?" else c.toString()))
        }
        out += CanvasOpRow(
            id = "journal-${j.id.ifBlank { j.at + "-" + j.mode }}",
            kind = CanvasOpKind.UPDATE,
            title = journalTitle(j),
            actor = j.providerLabel.ifBlank { rulesActor },
            summary = summary,
            time = clockLabelIso(j.at),
            status = opStatusDone(),
            tone = CanvasOpTone.DONE,
            target = CanvasOpTarget.DETAIL,
            detail = fields,
            note = L10n.t("cmp.d4.canvas.op.noteJournal"),
            sortKey = epochOfIso(j.at) ?: 0L,
        )
    }
    val receiptDocs = receipt?.docs.orEmpty().filter { it.changed || it.created }
    val journalDocSource = if (receiptDocs.isEmpty()) {
        journal.reversed().firstOrNull { !it.docs.isNullOrEmpty() }
    } else null
    if (receipt == null || receiptJournalId == null || journal.none { it.id == receiptJournalId }) {
        receipt?.let { r ->
            val modeWord = if (r.mode == "deep") L10n.t("update.deepWord") else L10n.t("update.shallowWord")
            val changedDocs = r.docs.count { it.changed || it.created }
            val summary = if (r.ok) {
                L10n.t("cmp.d4.canvas.op.receiptSummary", changedDocs, r.branchCount.takeIf { it >= 0 }?.toString() ?: "?")
            } else {
                L10n.t("cmp.d4.canvas.op.failedSummary")
            }
            val atMs = epochOfIso(r.at) ?: now
            out += CanvasOpRow(
                id = "receipt-${r.at.ifBlank { r.mode }}",
                kind = CanvasOpKind.UPDATE,
                title = if (r.mode == "deep") L10n.t("cmp.d4.canvas.op.deepTitle", project?.primaryBranch?.name?.takeIf { it.isNotBlank() } ?: "?")
                    else L10n.t("cmp.d4.canvas.op.shallowTitle", project?.primaryBranch?.name?.takeIf { it.isNotBlank() } ?: "?"),
                actor = r.providerLabel.ifBlank { rulesActor },
                summary = summary,
                time = if (r.at.isNotBlank()) clockLabelIso(r.at) else clockLabelEpoch(now),
                status = if (r.ok) opStatusDone() else opStatusFailed(),
                tone = if (r.ok) CanvasOpTone.DONE else CanvasOpTone.FAILED,
                target = CanvasOpTarget.DETAIL,
                detail = listOf(
                    CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvRepo"), repoName),
                    CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvAction"), modeWord),
                    CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvChange"), L10n.t("cmp.d4.canvas.op.docsChanged", changedDocs)),
                ) + if (r.ok) emptyList() else listOf(CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvReason"), updateFailureReason(r))),
                note = L10n.t("cmp.d4.canvas.op.noteReceipt"),
                sortKey = atMs,
                retry = if (r.ok) null else CanvasRetry.Update(r.mode == "deep"),
            )
        }
    }
    if (receiptDocs.isNotEmpty()) {
        val atMs = epochOfIso(receipt?.at) ?: now
        receiptDocs.take(3).forEach { d: DocChange ->
            out += docOpRow(
                id = "receipt-doc-${d.file}-${receipt?.at}",
                file = d.file,
                actor = receipt?.providerLabel?.ifBlank { rulesActor } ?: rulesActor,
                summary = if (d.created) L10n.t("cmp.d4.canvas.op.docCreated") else L10n.t("cmp.d4.canvas.op.docChanged"),
                time = if (receipt?.at.isNullOrBlank()) clockLabelEpoch(now) else clockLabelIso(receipt?.at),
                sortKey = atMs - 1,
            )
        }
    } else if (journalDocSource != null) {
        val j = journalDocSource
        val atMs = epochOfIso(j.at) ?: 0L
        (j.docs ?: emptyList()).take(3).forEach { file ->
            out += docOpRow(
                id = "journal-doc-${j.id.ifBlank { j.at }}-$file",
                file = file,
                actor = j.providerLabel.ifBlank { rulesActor },
                summary = L10n.t("cmp.d4.canvas.op.docJournalSummary"),
                time = clockLabelIso(j.at),
                sortKey = atMs - 1,
            )
        }
    }

    // ── Git：最近反馈 + 分支头事实（前者已记录成功提交时不再重复一条分支头）──
    var successfulCommitFeedback = false
    if (gitFeedback != null && gitFeedback.project == repoName) {
        val op = gitFeedback.op
        val first = gitFeedback.text.trim().lineSequence().firstOrNull { it.isNotBlank() }?.take(72)
        val title = when {
            op == "commit" -> L10n.t("cmp.d4.canvas.op.commitTitle", gitFeedback.message?.takeIf { it.isNotBlank() } ?: "?")
            else -> L10n.t("cmp.d4.canvas.op.gitOpTitle", op)
        }
        val summary = first?.takeIf { it.isNotBlank() } ?: if (gitFeedback.ok) opStatusDone() else opStatusFailed()
        successfulCommitFeedback = op == "commit" && gitFeedback.ok
        val detail = buildList {
            add(CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvRepo"), repoName))
            add(CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvAction"), op))
            add(CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvResult"), summary))
            gitFeedback.message?.takeIf { it.isNotBlank() }?.let {
                add(CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvMessage"), it.take(160)))
            }
        }
        out += CanvasOpRow(
            id = "git-${op}-${gitFeedback.at}",
            kind = CanvasOpKind.GIT,
            title = title,
            actor = gitActor,
            summary = summary,
            time = clockLabelEpoch(gitFeedback.at),
            status = if (gitFeedback.ok) opStatusDone() else opStatusFailed(),
            tone = if (gitFeedback.ok) CanvasOpTone.DONE else CanvasOpTone.FAILED,
            target = CanvasOpTarget.GIT,
            detail = detail,
            note = L10n.t("cmp.d4.canvas.op.noteGit"),
            sortKey = gitFeedback.at,
            retry = canvasGitRetry(gitFeedback),
        )
    }
    if (!successfulCommitFeedback) {
        val head = project?.branches?.firstOrNull { it.isCurrent && (it.headShort.isNotBlank() || it.headSubject.isNotBlank()) }
            ?: project?.branches?.firstOrNull { it.headShort.isNotBlank() || it.headSubject.isNotBlank() }
        if (project?.isReadable == true && head != null) {
            val subject = head.headSubject.ifBlank { "?" }
            val hash = head.headShort.ifBlank { "?" }
            val branchName = head.name.ifBlank { project.currentBranch?.takeIf { it.isNotBlank() } ?: "?" }
            val atMs = epochOfIso(head.headDate) ?: 0L
            out += CanvasOpRow(
                id = "head-${head.name.ifBlank { head.headShort }}",
                kind = CanvasOpKind.GIT,
                title = L10n.t("cmp.d4.canvas.op.gitHeadTitle", subject),
                actor = gitActor,
                summary = "$branchName · $hash",
                time = clockLabelIso(head.headDate).takeIf { it != "?" } ?: head.headAgo.ifBlank { "?" },
                status = opStatusDone(),
                tone = CanvasOpTone.DONE,
                target = CanvasOpTarget.GIT,
                commitHash = head.headShort.takeIf { it.isNotBlank() },
                detail = listOf(
                    CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvBranch"), branchName),
                    CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvCommit"), subject),
                    CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvHash"), hash),
                ),
                note = L10n.t("cmp.d4.canvas.op.noteHead"),
                sortKey = atMs,
            )
        }
    }

    return out.sortedWith(compareByDescending<CanvasOpRow> { it.sortKey }).take(20)
}

private fun docOpRow(id: String, file: String, actor: String, summary: String, time: String, sortKey: Long): CanvasOpRow =
    CanvasOpRow(
        id = id,
        kind = CanvasOpKind.DOC,
        title = L10n.t("cmp.d4.canvas.op.docTitle", file.ifBlank { "?" }),
        actor = actor,
        summary = summary,
        time = time,
        status = opStatusDone(),
        tone = CanvasOpTone.DONE,
        target = CanvasOpTarget.DETAIL,
        docFile = file.takeIf { it.isNotBlank() },
        detail = listOf(
            CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvFile"), file.ifBlank { "?" }),
            CanvasDetailField(L10n.t("cmp.d4.canvas.op.kvChange"), summary),
        ),
        note = L10n.t("cmp.d4.canvas.op.noteDoc"),
        sortKey = sortKey,
    )

fun opFilterOf(kind: CanvasOpKind): CanvasOpFilter? = when (kind) {
    CanvasOpKind.AI -> CanvasOpFilter.AI
    CanvasOpKind.UPDATE -> CanvasOpFilter.UPDATE
    CanvasOpKind.GIT -> CanvasOpFilter.GIT
    CanvasOpKind.DOC -> CanvasOpFilter.DOC
}

fun filterOperationRows(rows: List<CanvasOpRow>, filter: CanvasOpFilter): List<CanvasOpRow> =
    if (filter == CanvasOpFilter.ALL) rows else rows.filter { opFilterOf(it.kind) == filter }

fun operationFilterCounts(rows: List<CanvasOpRow>): Map<CanvasOpFilter, Int> = linkedMapOf(
    CanvasOpFilter.ALL to rows.size,
    CanvasOpFilter.AI to rows.count { it.kind == CanvasOpKind.AI },
    CanvasOpFilter.UPDATE to rows.count { it.kind == CanvasOpKind.UPDATE },
    CanvasOpFilter.GIT to rows.count { it.kind == CanvasOpKind.GIT },
    CanvasOpFilter.DOC to rows.count { it.kind == CanvasOpKind.DOC },
)

// ══════════════════ 执行记录（操作记录派生的紧凑子组件）══════════════════

enum class AgentStepState { DONE, CURRENT_AI, CURRENT_WAIT, FAILED, TODO }

data class CanvasAgentRun(
    val id: String,
    val runId: String?,
    val title: String,
    val backend: String,
    val agentLabel: String,
    val waiting: Boolean,
    val status: AiOperationStatus?,
    val kind: AiOperationKind?,
    val steps: List<String>,
    val stepDone: Int,
    val latestMessage: String,
    val updatedAt: Long,
    val operationKey: String,
    val pending: PendingPermission? = null,
) {
    val stepTotal: Int get() = steps.size.coerceAtLeast(1)
    val active: Boolean get() = waiting || status == AiOperationStatus.RUNNING
}

/**
 * 执行记录模型：线程日志派生紧凑卡；等待权限挂到运行中的第一条，无运行线程时挂第一条；
 * 完全没有线程只有 pending 时生成一张合成卡（来自 pending 的真实事实，不虚构线程）。
 */
fun canvasAgentRuns(threads: List<ThreadSummary>, pending: PendingPermission?): List<CanvasAgentRun> {
    val pendingIdx = when {
        pending == null || threads.isEmpty() -> -1
        else -> threads.indexOfFirst { it.running }.takeIf { it >= 0 } ?: 0
    }
    val runs = threads.mapIndexed { idx, t ->
        val waiting = pending != null && idx == pendingIdx
        val steps = threadSteps(t).ifEmpty { listOf(t.title) }.take(4)
        val total = steps.size.coerceAtLeast(1)
        val done = when {
            waiting -> max(0, total - 1)
            t.status == AiOperationStatus.SUCCEEDED -> total
            t.status == AiOperationStatus.RUNNING -> max(0, total - 1)
            t.status == AiOperationStatus.FAILED || t.status == AiOperationStatus.CANCELLED -> 0
            else -> 0
        }
        val backend = t.backend?.takeIf { it.isNotBlank() } ?: L10n.t("cmp.d4.canvas.op.actorAgent")
        CanvasAgentRun(
            id = t.operationId,
            runId = t.operationId,
            title = t.title.ifBlank { t.kind.name },
            backend = backend,
            agentLabel = "$backend · ACP",
            waiting = waiting,
            status = t.status,
            kind = t.kind,
            steps = steps,
            stepDone = done,
            latestMessage = t.latestMessage,
            updatedAt = t.updatedAt,
            operationKey = t.operationId.take(10),
            pending = if (waiting) pending else null,
        )
    }
    if (pending != null && pendingIdx < 0) {
        val title = pending.toolTitle.ifBlank { L10n.t("cmp.d4.thread.requestWrite") }
        val backend = pending.agentName.ifBlank { L10n.t("cmp.d4.canvas.op.actorAgent") }
        return runs + CanvasAgentRun(
            id = "pending-${pending.sessionId.ifBlank { "session" }}",
            runId = null,
            title = title,
            backend = backend,
            agentLabel = "$backend · ACP",
            waiting = true,
            status = null,
            kind = null,
            steps = listOf(title),
            stepDone = 0,
            latestMessage = pending.toolTitle.ifBlank { L10n.t("cmp.d4.thread.waitingWriteConfirm") },
            updatedAt = System.currentTimeMillis(),
            operationKey = pending.sessionId.ifBlank { "?" }.take(10),
            pending = pending,
        )
    }
    return runs
}

// ── Agent 子组件的执行日志（用户 2026-12-31：「执行的时候把 agent 的完整执行日志显示出来，执行完成再收拢即可」）──

/** 执行日志的展示态：执行中铺开（LIVE）；结束后默认收拢（COLLAPSED），用户点开才展开（EXPANDED）。 */
enum class AgentLogMode { LIVE, COLLAPSED, EXPANDED }

/**
 * [userOpen] 是用户手动态（null = 没点过）。执行中一律 LIVE；执行结束回到「没点过」= 收拢。
 * UI 里把用户态按 `run.active` 记忆：状态一翻就清零，「执行完自动收拢」不靠额外事件，也不会被用户在执行中点过一次就卡在展开。
 */
fun agentLogMode(active: Boolean, userOpen: Boolean? = null): AgentLogMode = when {
    active -> AgentLogMode.LIVE
    userOpen == true -> AgentLogMode.EXPANDED
    else -> AgentLogMode.COLLAPSED
}

/** 某次执行的完整日志，按时间正序；与「AI 活动日志」单读同一份 [AiLogEntry]，不另存一份。 */
fun agentRunLog(entries: List<AiLogEntry>, operationId: String?): List<AiLogEntry> =
    if (operationId == null) emptyList() else entries.filter { it.operationId == operationId }.sortedBy { it.timestamp }

private val clockSecFmt = DateTimeFormatter.ofPattern("HH:mm:ss")

/** 日志行的时间：到秒（执行中的日志几分几秒才有意义）。 */
fun clockLabelSeconds(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    clockSecFmt.format(Instant.ofEpochMilli(ms).atZone(zone))

fun agentStepStates(run: CanvasAgentRun): List<AgentStepState> {
    val total = run.stepTotal
    return List(total) { i ->
        when {
            i < run.stepDone -> AgentStepState.DONE
            run.waiting && i == total - 1 -> AgentStepState.CURRENT_WAIT
            run.status == AiOperationStatus.RUNNING && i == total - 1 -> AgentStepState.CURRENT_AI
            run.status == AiOperationStatus.FAILED && i == total - 1 -> AgentStepState.FAILED
            else -> AgentStepState.TODO
        }
    }
}

// ══════════════════ 受管文档同步视图 ══════════════════

enum class DocSyncState { CURRENT, MISSING, EMPTY, UNREADABLE, UNKNOWN }

/** 文档状态标签的 L10n 键：EMPTY/UNREADABLE 走各自独立标签，不再误用「缺失」或「受管文档」。 */
fun docSyncStateTagKey(state: DocSyncState): String? = when (state) {
    DocSyncState.CURRENT -> "cmp.d4.canvas.docCurrent"
    DocSyncState.MISSING -> "cmp.d4.canvas.docMissing"
    DocSyncState.EMPTY -> "cmp.d4.canvas.doc.emptyTag"
    DocSyncState.UNREADABLE -> "cmp.d4.canvas.doc.unreadableTag"
    DocSyncState.UNKNOWN -> null
}

data class DocSyncEntry(
    val file: String,
    val exists: Boolean?,
    val content: String?,
    val unreadable: Boolean,
    val state: DocSyncState,
)

/** 同步视图的文档清单：README/AGENTS/CLAUDE 等按引擎披露顺序，一起渲染、一起保持打开。 */
fun docSyncEntries(project: Project?, payload: DocsPayload?): List<DocSyncEntry> {
    val stack = docStack(project, payload) ?: return emptyList()
    val unreadable = payload?.unreadable.orEmpty().toSet()
    val contents = payload?.docs.orEmpty().associateBy { it.file }
    return stack.map { item ->
        val raw = contents[item.file]
        val content = raw?.content
        val bad = item.file in unreadable
        val state = when {
            bad -> DocSyncState.UNREADABLE
            item.exists == false -> DocSyncState.MISSING
            content != null && content.isBlank() -> DocSyncState.EMPTY
            item.exists == true || content != null -> DocSyncState.CURRENT
            else -> DocSyncState.UNKNOWN
        }
        DocSyncEntry(item.file, item.exists, content, bad, state)
    }
}

fun docSyncDotColorState(entry: DocSyncEntry): DocSyncState = entry.state

fun docSyncInitialSelection(entries: List<DocSyncEntry>, requested: String?): String? =
    entries.firstOrNull { it.file == requested }?.file
        ?: entries.firstOrNull { it.file.equals("README.md", ignoreCase = true) }?.file
        ?: entries.firstOrNull()?.file

fun docSyncSyncedCount(entries: List<DocSyncEntry>): Int = entries.count { it.state == DocSyncState.CURRENT }

// ══════════════════ Git 工作区 / 提交表单 / Git Tree ══════════════════

data class CanvasGitStatus(
    val branch: String,
    val clean: Boolean?,
    val modified: Long?,
    val untracked: Long?,
)

fun canvasGitStatus(project: Project?): CanvasGitStatus {
    if (project == null) return CanvasGitStatus("?", null, null, null)
    val branch = project.currentBranch?.takeIf { it.isNotBlank() }
        ?: project.defaultBranch?.takeIf { it.isNotBlank() }
        ?: "?"
    if (!project.isReadable) return CanvasGitStatus(branch, null, null, null)
    val dirty = project.dirty
    val dirtyOk = dirty?.ok == true
    // 工作区状态要与提交能力同源：dirty.ok 时用原始 modified/untracked（托管文档修改也算改动，
    // 否则会出现「有改动 / 0 修改」自相矛盾）；未知脏度才退回 userDirtyCount 或「?」。
    val mod = if (dirtyOk) dirty!!.modified.takeIf { it >= 0 } ?: project.userDirtyCount?.takeIf { it >= 0 }
        else project.userDirtyCount?.takeIf { it >= 0 }
    val untracked = if (dirtyOk) dirty!!.untracked.takeIf { it >= 0 } ?: project.untrackedCount?.takeIf { it >= 0 }
        else project.untrackedCount?.takeIf { it >= 0 }
    val clean = when {
        dirtyOk -> dirty!!.clean
        mod != null || untracked != null -> (mod ?: 0L) == 0L && (untracked ?: 0L) == 0L
        else -> null
    }
    return CanvasGitStatus(branch, clean, mod, untracked)
}

private val conventionalPrefix = Regex("^[A-Za-z]+(\\([^)]*\\))?\\s*:")

/** 提交表单的消息拼接：已带 type 前缀时不叠第二层；说明追加空行；空标题返回 null（按钮禁用）。 */
fun commitMessageFor(type: String, title: String, description: String): String? {
    val t = title.trim()
    if (t.isEmpty()) return null
    val head = if (conventionalPrefix.containsMatchIn(t)) t else "${type.trim().ifBlank { "chore" }}: $t"
    val d = description.trim()
    return if (d.isEmpty()) head else "$head\n\n$d"
}

fun canSubmitInlineCommit(busy: Boolean, message: String?, status: CanvasGitStatus, isGit: Boolean): Boolean =
    !busy && isGit && message != null && status.clean != true

/**
 * 内联提交表单是整仓提交，表单上要明说会带走多少个文件（已修改 + 未跟踪；缺字段显示「?」，不回落成 0）。
 */
fun inlineCommitFileCount(status: CanvasGitStatus): String {
    val m = status.modified
    val u = status.untracked
    return if (m == null || u == null) "?" else (m + u).toString()
}

/** Git 操作白名单（与引擎同源；客户端不扩危险操作）。 */
val CANVAS_GIT_OPS: List<String> = listOf("pull", "push", "fetch", "stash", "unstash")

// ── Git 最新提交（主面板小栏目）：优先 git log，引擎没给时退回分支头事实（不伪造）──

data class CanvasGitLatest(
    val hash: String,
    val subject: String,
    val refLabel: String,
    val time: String,
    val lane: Int,
)

fun latestGitRows(project: Project?, log: GitLogPayload?, limit: Int = 2): List<CanvasGitLatest> {
    val commits = log?.commits.orEmpty()
    if (commits.isNotEmpty()) {
        val cur = project?.currentBranch.orEmpty()
        return commits.take(limit).mapIndexed { idx, c ->
            val refs = parseGitRefs(c.refs, cur)
            val label = refs.firstOrNull()?.label ?: cur.ifBlank { "?" }
            CanvasGitLatest(
                hash = c.short.ifBlank { c.hash.take(7) }.ifBlank { "?" },
                subject = c.subject.ifBlank { "?" },
                refLabel = label,
                time = clockLabelIso(c.date),
                lane = idx % 2,
            )
        }
    }
    if (project == null || !project.isReadable) return emptyList()
    val sorted = project.branches
        .filter { it.headShort.isNotBlank() || it.headSubject.isNotBlank() }
        .sortedWith(
            compareByDescending<Branch> { it.isCurrent }
                .thenByDescending { epochOfIso(it.headDate) ?: Long.MIN_VALUE }
                .thenBy { it.name }
        )
    val seen = HashSet<String>()
    val rows = ArrayList<CanvasGitLatest>()
    sorted.forEach { b ->
        val key = b.headShort.ifBlank { b.headSubject }
        if (seen.add(key)) {
            rows += CanvasGitLatest(
                hash = b.headShort.ifBlank { "?" },
                subject = b.headSubject.ifBlank { "?" },
                refLabel = b.name.ifBlank { "?" },
                time = clockLabelIso(b.headDate).takeIf { it != "?" } ?: b.headAgo.ifBlank { "?" },
                lane = rows.size % 2,
            )
        }
    }
    return rows.take(limit)
}

// ── Git Tree 模型（父子关系来自引擎 git log 输出；分支泳道由纯函数排版）──

enum class GitRefKind { CURRENT, REMOTE, TAG, BRANCH }

data class GitRefChip(val label: String, val kind: GitRefKind)

data class GitTreeRow(
    val hash: String,
    val short: String,
    val subject: String,
    val author: String,
    val time: String,
    val refs: List<GitRefChip>,
    val lane: Int,
    val merge: Boolean,
)

data class GitTreeEdge(val fromRow: Int, val toRow: Int, val fromLane: Int, val toLane: Int)

data class GitTreeData(
    val rows: List<GitTreeRow>,
    val edges: List<GitTreeEdge>,
    val laneCount: Int,
    val branchNames: List<String>,
    val truncated: Boolean,
)

fun parseGitRefs(raw: List<String>, currentBranch: String): List<GitRefChip> {
    val parts = raw.flatMap { it.split(",") }.map { it.trim() }.filter { it.isNotEmpty() }
    return parts.map { r ->
        when {
            r.startsWith("HEAD ->") || r == "HEAD" -> GitRefChip(r.replace(" -> ", " → "), GitRefKind.CURRENT)
            r.startsWith("tag:") || r.startsWith("tag ") -> {
                val name = r.removePrefix("tag:").removePrefix("tag ").trim()
                GitRefChip("tag ${name.ifBlank { "?" }}", GitRefKind.TAG)
            }
            r.startsWith("origin/") || r.startsWith("upstream/") -> GitRefChip(r, GitRefKind.REMOTE)
            r == currentBranch -> GitRefChip(r, GitRefKind.CURRENT)
            else -> GitRefChip(r, GitRefKind.BRANCH)
        }
    }
}

fun buildGitTree(payload: GitLogPayload, currentBranch: String): GitTreeData {
    val commits = payload.commits
    if (commits.isEmpty()) {
        return GitTreeData(emptyList(), emptyList(), 0, payload.branches.map { it.name }.filter { it.isNotBlank() }, payload.truncated == true)
    }
    val pending = ArrayList<String?>()
    val lanes = IntArray(commits.size) { -1 }
    for (i in commits.indices) {
        val c = commits[i]
        var lane = pending.indexOf(c.hash)
        if (lane < 0) {
            lane = pending.indexOfFirst { it == null }
            if (lane < 0) {
                lane = pending.size
                pending.add(null)
            }
        }
        lanes[i] = lane
        // 任何正在等待该提交的泳道都在这里汇合，清空避免陈旧预期误配后续提交
        for (k in pending.indices) if (pending[k] == c.hash) pending[k] = null
        val parents = c.parents.filter { it.isNotBlank() }
        if (parents.isNotEmpty()) {
            val first = parents.first()
            val existing = pending.indexOfFirst { it == first }
            // 父提交已在别的泳道等待（分叉汇合）：本泳道收束，不重复占用
            pending[lane] = if (existing >= 0 && existing != lane) null else first
            for (p in parents.drop(1)) {
                if (pending.contains(p)) continue
                val free = (0 until pending.size).firstOrNull { k -> k != lane && pending[k] == null } ?: -1
                if (free >= 0) pending[free] = p else pending.add(p)
            }
        }
    }
    val indexByHash = HashMap<String, Pair<Int, Int>>()
    commits.forEachIndexed { i, c ->
        if (c.hash.isNotBlank()) indexByHash.putIfAbsent(c.hash, i to lanes[i])
    }
    val rows = commits.mapIndexed { i, c ->
        GitTreeRow(
            hash = c.hash,
            short = c.short.ifBlank { c.hash.take(7) }.ifBlank { "?" },
            subject = c.subject.ifBlank { "?" },
            author = c.author.ifBlank { "?" },
            time = clockLabelIso(c.date).takeIf { it != "?" } ?: c.date.take(16).ifBlank { "?" },
            refs = parseGitRefs(c.refs, currentBranch),
            lane = lanes[i],
            merge = c.parents.size > 1,
        )
    }
    val edges = ArrayList<GitTreeEdge>()
    commits.forEachIndexed { i, c ->
        c.parents.filter { it.isNotBlank() }.forEach { p ->
            val target = indexByHash[p] ?: return@forEach
            edges += GitTreeEdge(i, target.first, lanes[i], target.second)
        }
    }
    val branchNames = payload.branches.map { it.name }.filter { it.isNotBlank() }
        .ifEmpty { listOf(currentBranch.ifBlank { "?" }) }
    val laneCount = (lanes.maxOrNull() ?: 0) + 1
    return GitTreeData(rows, edges, laneCount, branchNames, payload.truncated == true)
}

/** Git Tree 加载失败/引擎不支持时的分支头快照（只展示事实，不画父子连线）。 */
fun branchHeadSnapshot(project: Project?): List<GitTreeRow> {
    if (project == null || !project.isReadable) return emptyList()
    return project.branches
        .filter { it.headShort.isNotBlank() || it.headSubject.isNotBlank() }
        .sortedWith(compareByDescending<Branch> { it.isCurrent }.thenByDescending { epochOfIso(it.headDate) ?: Long.MIN_VALUE })
        .mapIndexed { i, b ->
            GitTreeRow(
                hash = b.head,
                short = b.headShort.ifBlank { "?" },
                subject = b.headSubject.ifBlank { "?" },
                author = "?",
                time = clockLabelIso(b.headDate).takeIf { it != "?" } ?: b.headAgo.ifBlank { "?" },
                refs = listOf(GitRefChip(b.name.ifBlank { "?" }, if (b.isCurrent) GitRefKind.CURRENT else GitRefKind.BRANCH)),
                lane = i % 2,
                merge = false,
            )
        }
}

// ══════════════════ 项目说明（子组件事实摘要）══════════════════

data class CanvasBriefFacts(
    val docsManaged: Int,
    val docsCurrent: Int,
    val docsMissing: Int,
    val opCount: Int,
    val aiCount: Int,
    val gitCount: Int,
    val latestCommit: CanvasGitLatest?,
    val pulse: PulseFacts,
    val coverage: Int?,
)

fun canvasBriefFacts(project: Project?, docs: DocsPayload?, rows: List<CanvasOpRow>, gitLog: GitLogPayload?): CanvasBriefFacts {
    val entries = docSyncEntries(project, docs)
    val latest = latestGitRows(project, gitLog, limit = 1).firstOrNull()
    return CanvasBriefFacts(
        docsManaged = entries.size,
        docsCurrent = entries.count { it.state == DocSyncState.CURRENT },
        docsMissing = entries.count { it.state == DocSyncState.MISSING },
        opCount = rows.size,
        aiCount = rows.count { it.kind == CanvasOpKind.AI },
        gitCount = rows.count { it.kind == CanvasOpKind.GIT },
        latestCommit = latest,
        pulse = pulseFacts(project),
        coverage = docCoveragePercent(project),
    )
}
