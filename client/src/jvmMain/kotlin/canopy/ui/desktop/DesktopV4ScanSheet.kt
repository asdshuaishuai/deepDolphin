// DesktopV4ScanSheet.kt —— v0.4 综合预览的「添加 / 扫描仓库」对话框。
//
// 【业务口径复用旧 ScanSheet】路径三态 / 表单校验 / 逐项目「新增 / 已在册」推导 / 聚合披露全部复用既有
// 纯函数与 AppModel.scanProjects / addProjectPath；目录选择仍用 CMP 自绘 DirectoryPickerDialog（不回归 OS 原生）。
// 【v0.4 外观与动效】SheetSurface 弹层 + D4 令牌组件；扫描进行时标题下有一条绘制期驱动的扫描光束
// （减少动效时退化为静态强调条）；结果列表逐项保留失败/已在册原因，不静默过滤。

package canopy.ui.desktop

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import canopy.ui.AppModel
import canopy.ui.DirectoryPickerDialog
import canopy.ui.FluentIcon
import canopy.ui.IconBox
import canopy.ui.L10n
import canopy.ui.Motion
import canopy.ui.Palette
import canopy.ui.PathKind
import canopy.ui.Radius
import canopy.ui.ScanRow
import canopy.ui.SheetPresence
import canopy.ui.SheetSurface
import canopy.ui.Space
import canopy.ui.Type
import canopy.ui.extractCount
import canopy.ui.prepareScanRoot
import canopy.ui.scanRootProblem
import java.io.File

private const val SCAN_DEPTH_CHOICES = 6

@Composable
fun DesktopScanSheet(model: AppModel, initialSingle: Boolean, present: Boolean) {
    var single by remember { mutableStateOf(initialSingle) }
    var path by remember { mutableStateOf(System.getProperty("user.home") ?: "") }
    var name by remember { mutableStateOf("") }
    var depth by remember { mutableStateOf("2") }
    val busy by model.busyAction.collectAsState()
    val outcome by model.scanOutcome.collectAsState()
    val lastResult by model.lastResult.collectAsState()
    var showDirPicker by remember { mutableStateOf(false) }

    // 每次打开按入口同步模式（综合预览页头默认批量；文件菜单也能打开），保留上次输入路径/草稿。
    LaunchedEffect(present, initialSingle) {
        if (present) single = initialSingle
    }

    fun classify(p: String): PathKind = when {
        p.isBlank() || !File(p).exists() -> PathKind.MISSING
        File(p).isDirectory -> PathKind.DIRECTORY
        else -> PathKind.FILE
    }
    val preparedPath = prepareScanRoot(path) { classify(it) }
    val pathProblem = scanRootProblem(path, classify(path.trim()))
    val depthInt = depth.trim().toIntOrNull()
    val depthProblem = if (single) null else if (depthInt == null || depthInt !in 1..6) L10n.t("cmp.scan.depthRange") else null
    val canRun = !busy && preparedPath != null && depthProblem == null

    DirectoryPickerDialog(
        present = showDirPicker,
        current = path,
        onPick = {
            path = it
            showDirPicker = false
        },
        onDismiss = { showDirPicker = false },
    )

    SheetPresence(present = present, onDismissRequest = { model.closeScanSheet() }) { motion ->
        SheetSurface(
            Modifier.fillMaxWidth(0.48f).fillMaxHeight(0.78f),
            motion,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        ) {
            Column(Modifier.fillMaxSize().padding(Space.lg), verticalArrangement = Arrangement.spacedBy(Space.md)) {
                // ── 标题行 ──
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.width(32.dp).height(32.dp).clip(RoundedCornerShape(Radius.control))
                            .background(Palette.Accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) { IconBox(FluentIcon.Scan, size = 18.dp, tint = Palette.AccentText) }
                    Spacer(Modifier.width(Space.sm))
                    Column(Modifier.weight(1f)) {
                        Text(L10n.t("cmp.d4.addScan"), style = Type.title)
                        Text(
                            if (single) L10n.t("cmp.scan.singleSubtitle") else L10n.t("cmp.scan.batchSubtitle"),
                            style = Type.label, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    D4ToolButton(FluentIcon.Dismiss, onClick = { model.closeScanSheet() }, description = L10n.t("common.close"))
                }
                ScanBeam(active = busy, modifier = Modifier.fillMaxWidth().height(3.dp))

                // ── 模式切换 ──
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
                    D4MiniButton(
                        L10n.t("cmp.scan.singleTab"),
                        { single = true },
                        container = if (single) Palette.Accent else Palette.Inlay,
                        onContainer = if (single) Palette.OnAccent else Palette.TextSecondary,
                        enabled = !busy,
                    )
                    D4MiniButton(
                        L10n.t("scan.tab.batch"),
                        { single = false },
                        container = if (!single) Palette.Accent else Palette.Inlay,
                        onContainer = if (!single) Palette.OnAccent else Palette.TextSecondary,
                        enabled = !busy,
                    )
                    Spacer(Modifier.weight(1f))
                    if (busy) {
                        D4LiveDot(Palette.Accent, size = 7.dp)
                        Spacer(Modifier.width(Space.xs))
                        Text(L10n.t("cmp.scan.busy"), style = Type.micro, color = Palette.AccentText)
                    }
                }

                // ── 路径 + 目录选择 ──
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    D4TextField(
                        value = path,
                        onValueChange = { path = it },
                        modifier = Modifier.weight(1f),
                        placeholder = if (single) L10n.t("cmp.scan.pathLabel") else L10n.t("cmp.scan.rootLabel"),
                        enabled = !busy,
                    )
                    D4MiniButton(
                        L10n.t("cmp.scan.pickDirectory"),
                        { showDirPicker = true },
                        enabled = !busy,
                        icon = FluentIcon.FolderOpen,
                    )
                }

                if (single) {
                    D4TextField(
                        value = name,
                        onValueChange = { name = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = L10n.t("cmp.scan.nameOptional"),
                        enabled = !busy,
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Text(L10n.t("cmp.scan.depthShort"), style = Type.micro, color = Palette.TextSecondary)
                        D4TextField(
                            value = depth,
                            onValueChange = { depth = it.trim().take(1) },
                            modifier = Modifier.width(64.dp),
                            placeholder = "2",
                            enabled = !busy,
                        )
                        (1..SCAN_DEPTH_CHOICES).forEach { d ->
                            val selected = depth.trim() == d.toString()
                            D4MiniButton(
                                "$d",
                                { depth = d.toString() },
                                container = if (selected) Palette.Accent else Palette.Inlay,
                                onContainer = if (selected) Palette.OnAccent else Palette.TextSecondary,
                                enabled = !busy,
                            )
                        }
                    }
                    Text(L10n.t("cmp.scan.depthLabel"), style = Type.micro, color = Palette.TextTertiary)
                }

                pathProblem?.let { D4Inset(Modifier.fillMaxWidth(), androidx.compose.foundation.layout.PaddingValues(horizontal = Space.sm, vertical = Space.xs)) {
                    IconBox(FluentIcon.Warning, size = 14.dp, tint = Palette.AmberText)
                    Spacer(Modifier.width(Space.xs))
                    Text(it, style = Type.micro, color = Palette.AmberText)
                } }
                depthProblem?.let { D4Inset(Modifier.fillMaxWidth(), androidx.compose.foundation.layout.PaddingValues(horizontal = Space.sm, vertical = Space.xs)) {
                    IconBox(FluentIcon.Warning, size = 14.dp, tint = Palette.AmberText)
                    Spacer(Modifier.width(Space.xs))
                    Text(it, style = Type.micro, color = Palette.AmberText)
                } }

                // ── 结果 / 覆盖度 / 逐项结论（保留引擎原因，不静默过滤）──
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    if (!single) {
                        val oc = outcome
                        when {
                            oc == null -> D4EmptyNote(L10n.t("cmp.scan.notRun"))
                            oc.error != null -> D4Inset(Modifier.fillMaxWidth()) {
                                IconBox(FluentIcon.ErrorCircle, size = 16.dp, tint = Palette.RedText)
                                Spacer(Modifier.width(Space.sm))
                                Text(L10n.t("cmp.scan.failedWith", oc.error), style = Type.label, color = Palette.RedText, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                            else -> {
                                Text(L10n.t("cmp.scan.lastRun", oc.root, oc.depth), style = Type.label, color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (oc.rows.isEmpty()) {
                                    D4EmptyNote(L10n.t("cmp.scan.noneFound"))
                                } else {
                                    oc.rows.forEach { row -> ScanResultRow(row) }
                                }
                                oc.aggregate.lines().forEachIndexed { i, line ->
                                    Text(
                                        line, style = Type.micro,
                                        color = if (i == 0) Palette.TextSecondary else Palette.AmberText,
                                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                val derivedNew = oc.rows.count { !it.existing }
                                val derivedExisting = oc.rows.count { it.existing }
                                if (derivedNew.toLong() != extractCount(oc.aggregate, L10n.t("cmp.scan.addedLabel")) ||
                                    derivedExisting.toLong() != extractCount(oc.aggregate, L10n.t("cmp.scan.existing"))
                                ) {
                                    Text(
                                        L10n.t("cmp.scan.tallyMismatch", derivedNew, derivedExisting),
                                        style = Type.micro, color = Palette.AmberText,
                                    )
                                }
                            }
                        }
                    } else {
                        lastResult?.let {
                            D4Inset(Modifier.fillMaxWidth()) {
                                IconBox(
                                    if (it.contains("✗")) FluentIcon.Warning else FluentIcon.CheckmarkCircle,
                                    size = 16.dp, tint = if (it.contains("✗")) Palette.AmberText else Palette.GreenText,
                                )
                                Spacer(Modifier.width(Space.sm))
                                Text(it, style = Type.label, color = Palette.TextSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                // ── 底部按钮 ──
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Spacer(Modifier.weight(1f))
                    D4MiniButton(L10n.t("common.close"), { model.closeScanSheet() })
                    D4PrimaryButton(
                        text = if (busy) L10n.t("cmp.scan.busy") else if (single) L10n.t("scan.add") else L10n.t("cmp.scan.runBtn"),
                        onClick = {
                            val p = preparedPath ?: return@D4PrimaryButton
                            if (single) model.addProjectPath(p, name.trim().takeIf { it.isNotEmpty() })
                            else model.scanProjects(p, depthInt ?: 2)
                        },
                        enabled = canRun,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScanResultRow(row: ScanRow) {
    D4Inset(Modifier.fillMaxWidth(), androidx.compose.foundation.layout.PaddingValues(horizontal = Space.sm, vertical = Space.xs)) {
        D4Tag(
            if (row.existing) L10n.t("cmp.scan.existing") else L10n.t("gitop.kind.added"),
            if (row.existing) Palette.Inlay else Palette.Green,
        )
        Spacer(Modifier.width(Space.sm))
        Text(row.name.ifBlank { "?" }, style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary, maxLines = 1, modifier = Modifier.width(120.dp))
        Text(row.path, style = Type.micro, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

/** 扫描光束：忙碌时循环扫过；动画值在 Canvas 绘制期读取，减少动效时静态强调条。 */
@Composable
private fun ScanBeam(active: Boolean, modifier: Modifier = Modifier) {
    if (!active) {
        Box(modifier.clip(RoundedCornerShape(999.dp)).background(Palette.BarTrack))
        return
    }
    if (Motion.reducedMotion) {
        Box(modifier.clip(RoundedCornerShape(999.dp)).background(Palette.Accent))
        return
    }
    val transition = rememberInfiniteTransition(label = "scanBeam")
    val position = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "scanBeamPos",
    )
    Canvas(modifier.clip(RoundedCornerShape(999.dp)).background(Palette.BarTrack)) {
        val x = -size.width * 0.45f + position.value * size.width * 1.45f
        drawRect(
            brush = Brush.horizontalGradient(
                listOf(Color.Transparent, Palette.Accent, Palette.OnAccent, Palette.Accent, Color.Transparent),
                startX = x,
                endX = x + size.width * 0.38f,
            ),
            topLeft = Offset(0f, 0f),
            size = androidx.compose.ui.geometry.Size(size.width, size.height),
        )
    }
}
