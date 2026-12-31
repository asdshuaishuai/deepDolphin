// CommitSheet.kt —— 勾选文件级提交单（mac CommitSheetView.swift 的 Compose 对位）。
//
// 【数据面，如实标注（与 mac 的差异）】mac 的清单来自引擎 `git status <项目> --json`
// （恒发 ok/entries/total/project，条目带 xy + 归一化 kind，rename 行是拼好的
// "old -> new"）；本机引擎**没有** git status 子命令（真机实测：
// `cambium git status vtest --json` → ok=false「未知操作：status（支持
// pull/push/commit/stash/unstash/fetch）」）。可行最接近形态 = 引擎 `status <项目> --json`
// 的 dirty.files（真机实测：纯路径数组，无 xy、无 per-file kind；改名在两侧各自出现、
// 没有 "old -> new" 整条形态）——行上只有路径，不造假 kind 徽标。
//
// 【提交口径】提交走 `git commit <项目> --message M --paths a,b`：引擎只暂存并提交勾选的路径
// （引擎仓 AGENTS.md 不变量 166，2026-12-30 加固：`:(literal)` 字面量匹配、勾了却暂存不了的路径整次失败）。
// 2026-12-31 之前本机引擎拒收 `--paths`，这张单只能「全选才可提交」；对齐之后部分勾选也能提交，
// 而且**永远带 --paths**：清单只列前 30 个路径，全选也不等于整仓，没列出的改动不会被悄悄带进去。
// 文件名含英文逗号的路径 CLI 表达不出来——按钮禁用并说清，不让引擎去撞。
//
// 【默认勾选策略】对位 mac CommitSheetView.swift:196：装载后 selected = 全部条目。

package canopy.ui

import canopy.engine.gitOpPathsProblem
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.PaddingValues

// ── 纯函数层（判据见 CommitSheetTest）──

/**
 * 默认勾选集（mac CommitSheetView.swift:196 对位：装载后全选）。
 * 空清单 → 空集（clean 态不渲染清单，也不会走到提交）。
 */
fun defaultCommitSelection(files: List<String>): Set<String> = files.toSet()

/**
 * 部分勾选的披露行；全选 / 空清单 / 没勾 = null（不渲染——空话比没话说更糟）：
 * 说清这次只提交勾选的子集，未勾选的留在工作区。
 */
fun partialCommitNote(files: List<String>, selected: Set<String>): String? =
    if (files.isNotEmpty() && selected.isNotEmpty() && selected.size < files.size) {
        L10n.t("cmp.commit.noPathsNote", selected.size, files.size)
    } else {
        null
    }

/** 勾选集里第一个文件名带英文逗号的路径：CLI `--paths a,b` 表达不出来，提交前就得拦下并说清。 */
fun commitSelectionCommaProblem(selected: Set<String>): String? = gitOpPathsProblem(selected.toList())

/**
 * 提交可用性：非 busy + 清单非空 + **至少勾一个**（经引擎 `--paths` 只提交勾选的）+ 勾选里没有带逗号的路径
 * + 信息拼得出（commitMessage != null：空白信息引擎直接拒）+ 工作区不干净（干净时引擎必拒）。
 */
/** 引擎清单里没列出来的改动数（dirty.files 有上限，dirty.total 是真实数；只增不减，不为负）。 */
fun unlistedDirtyCount(total: Long, listed: Int): Long = (total - listed).coerceAtLeast(0)

fun canSubmitCommitSheet(
    files: List<String>,
    selected: Set<String>,
    typedMessage: String?,
    busy: Boolean,
    clean: Boolean,
): Boolean = !busy && files.isNotEmpty() && selected.isNotEmpty() && selected.all { it in files } &&
        commitSelectionCommaProblem(selected) == null && typedMessage != null && !clean

// ── 提交单（sheet 形态对位 mac：标题行 / 清单四态 / 底部信息+提交）──

@Composable
fun CommitSheet(model: AppModel, project: String, present: Boolean) {
    val detail by model.detail.collectAsState()
    val detailState by model.detailState.collectAsState()
    val busy by model.busyAction.collectAsState()
    val feedback by model.gitFeedback.collectAsState()

    // 打开即重读（openCommitSheet 里已触发 loadDetail）；勾选集/信息是本弹窗的草稿
    var selected by remember(project) { mutableStateOf<Set<String>>(emptySet()) }
    var initialized by remember(project) { mutableStateOf(false) }
    var message by remember(project) { mutableStateOf("") }
    var commitType by remember(project) { mutableStateOf<String?>(null) }

    val p = detail?.projects?.firstOrNull { it.name == project }
    val dirty = p?.dirty
    val files = dirty?.files.orEmpty()

    // 清单到货 → 默认全选（mac 对位：selected = Set(entries.map(\.file))，只做一次）
    LaunchedEffect(files) {
        if (!initialized && files.isNotEmpty()) {
            selected = defaultCommitSelection(files)
            initialized = true
        }
    }
    // 提交成功才关弹窗（mac「失败不弹走」：失败原因留在用户正盯着的这张弹窗里）
    LaunchedEffect(feedback) {
        val fb = feedback ?: return@LaunchedEffect
        if (fb.op == "commit" && fb.project == project && fb.ok) {
            model.closeCommitSheet()
        }
    }

    SheetPresence(present = present, onDismissRequest = { model.closeCommitSheet() }) { motion ->
        // 清单态按内容收缩：原来固定占窗口 66% 高，4 个文件时中间空一大片（Aero 真窗口实拍抓到）；
        // 空态 / 干净态仍用 weight 铺满，居中提示的位置不变。清单超过窗口一半时自己滚
    BoxWithConstraints {
        SheetSurface(Modifier.fillMaxWidth(0.5f).heightIn(max = maxHeight * 0.66f), motion, verticalArrangement = Arrangement.spacedBy(Space.md)) {
            // ── 标题行（mac：标题 + 项目名副行 + 关闭）──
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(L10n.t("detail.commitChanges"), style = Type.title)
                    Text(project, style = Type.label)
                }
                IconButton(FluentIcon.Dismiss, onClick = { model.closeCommitSheet() })
            }

            // ── 主体四态（mac Phase 对位：loading / clean / failed / 清单）──
            //     「干净」与「读失败」必须分开：前者是事实，后者是降级。
            when {
                // 失败态必须排在「加载中」前面：loadDetail 一进来就清空旧详情，
                // 原来的顺序让读失败时永远转圈
                detailState is LoadState.Failed -> Box(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("⚠ " + L10n.t("gitop.commitSheet.readFailed"), style = Type.section.copy(color = Palette.AmberText))
                        Spacer(Modifier.height(Space.xs))
                        Text((detailState as LoadState.Failed).reason, style = Type.label, maxLines = 3)
                    }
                }
                detailState is LoadState.Loading || p == null -> Box(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = Palette.AccentText, strokeWidth = 2.dp)
                        Spacer(Modifier.height(Space.sm))
                        Text(L10n.t("gitop.commitSheet.loading"), style = Type.label)
                    }
                }
                dirty == null -> Box(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("⚠ " + L10n.t("gitop.commitSheet.readFailed"), style = Type.section.copy(color = Palette.AmberText))
                        Spacer(Modifier.height(Space.xs))
                        Text(L10n.t("cmp.err.noDirty"), style = Type.label)
                    }
                }
                !dirty.ok -> Box(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("⚠ " + L10n.t("gitop.commitSheet.readFailed"), style = Type.section.copy(color = Palette.AmberText))
                        Spacer(Modifier.height(Space.xs))
                        Text(dirty.err ?: L10n.t("cmp.err.noReason"), style = Type.label, maxLines = 3)
                    }
                }
                dirty.clean || files.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth()) {
                    Text(
                        L10n.t("gitop.commitSheet.clean"),
                        style = Type.body.copy(color = Palette.TextSecondary),
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                // 不用 ScrollColumn：它内部 fillMaxSize，会把这个盒子撑到上限；清单要按内容收缩、超过一半窗口才滚
                else -> Column(
                    Modifier.fillMaxWidth().heightIn(max = this@BoxWithConstraints.maxHeight * 0.5f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    files.forEach { f ->
                        val checked = f in selected
                        val rowInteraction = remember { MutableInteractionSource() }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                // 勾选 = 悬停底那一档常驻；未勾选悬停才出底；按下走按下面
                                .subtleLayer(
                                    rowInteraction,
                                    radius = Radius.control,
                                    idle = if (checked) Palette.CardHover else Color.Transparent,
                                    hover = Palette.CardHover,
                                    pressed = Palette.CardPressed,
                                )
                                .clickable(interactionSource = rowInteraction, indication = null) {
                                    selected = if (checked) selected - f else selected + f
                                }
                                .padding(horizontal = Space.sm, vertical = 5.dp),
                        ) {
                            IconBox(
                                if (checked) FluentIcon.CheckboxChecked else FluentIcon.CheckboxUnchecked,
                                size = 18.dp,
                                tint = if (checked) Palette.AccentText else Palette.TextSecondary,
                            )
                            Spacer(Modifier.width(Space.sm))
                            // 引擎 dirty.files 只有路径（无 xy/kind，见文件头）——不造假徽标
                            Text(
                                f,
                                style = Type.label.copy(fontFamily = FontFamily.Monospace, color = Palette.TextPrimary),
                                maxLines = 1,
                            )
                        }
                    }
                    // 引擎 dirty.files 最多只发前 30 个路径；改动更多时必须说出来——
                    // 提交永远带勾选集，所以清单看着是「30/30 已选」，没列出的改动**不会**进去（和整仓提交不是一回事）
                    val unlisted = unlistedDirtyCount(dirty.total, files.size)
                    if (unlisted > 0) {
                        Text(L10n.t("cmp.commit.unlisted", files.size, unlisted, dirty.total), style = Type.label, color = Palette.AmberText)
                    }
                }
            }

            // ── 底部：计数 + 全选切换 + 类型 + 信息 + 提交（只在清单态出现，mac 同款）──
            if (dirty != null && dirty.ok && !dirty.clean && files.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Stroke))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        Text(L10n.t("gitop.commitSheet.selectedCount", selected.size, files.size), style = Type.label)
                        val toggleInteraction = remember { MutableInteractionSource() }
                        Text(
                            if (selected.size == files.size) L10n.t("gitop.commitSheet.deselectAll") else L10n.t("gitop.commitSheet.selectAll"),
                            style = Type.label.copy(color = Palette.AccentText, fontWeight = FontWeight.SemiBold),
                            modifier = Modifier
                                // 文字动作：悬停出底、按下走按下面（与 ActionText 同一套层反馈）
                                .subtleLayer(toggleInteraction, radius = Radius.chip)
                                .clickable(interactionSource = toggleInteraction, indication = null) {
                                    selected = if (selected.size == files.size) emptySet() else defaultCommitSelection(files)
                                }
                                .padding(horizontal = Space.md, vertical = Space.xs),
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            L10n.t("cmp.commit.allNote"),
                            style = Type.micro,
                        )
                    }
                    // 类型前缀（复用既有类型选择：词表 + 拼装判定都在 ProjectDetailView.kt 纯函数层）
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        Text(L10n.t("cgraph.dim.type"), style = Type.label)
                        Spacer(Modifier.width(Space.xs))
                        listOf(null).plus(COMMIT_TYPE_WORDS).forEach { t ->
                            val sel = commitType == t
                            val typeInteraction = remember { MutableInteractionSource() }
                            Text(
                                t ?: L10n.t("cmp.commit.noKind"),
                                style = Type.micro.copy(fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal),
                                color = if (sel) Palette.OnAccent else Palette.TextSecondary,
                                modifier = Modifier
                                    // 未选中的胶囊静置就是悬停底那一档（放在浮层底上要看得见是个胶囊）；
                                    // 选中的按下还是 accent、只是压暗——选中态不丢
                                    .subtleLayer(
                                        typeInteraction,
                                        radius = 999.dp,
                                        idle = if (sel) Palette.Accent else Palette.CardHover,
                                        hover = if (sel) Palette.AccentHover else Palette.CardHover,
                                        pressed = if (sel) pressedOf(Palette.Accent, Palette.OnAccent) else Palette.CardPressed,
                                    )
                                    .clickable(interactionSource = typeInteraction, indication = null) { commitType = t }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    val typed = commitMessage(commitType, message)
                    val partial = partialCommitNote(files, selected)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        OutlinedTextField(
                            colors = fluentTextFieldColors(),
                            value = message,
                            onValueChange = { message = it },
                            placeholder = { Text(L10n.t("gitop.commitSheet.messagePlaceholder"), style = Type.micro) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            textStyle = Type.body,
                        )
                        Button(
                            // 永远带勾选集：全选也不等于整仓（清单有上限），没列出的改动不悄悄带进去
                            onClick = { typed?.let { model.gitOp("commit", project, it, selected.toList()) } },
                            enabled = canSubmitCommitSheet(files, selected, typed, busy, clean = false),
                            shape = RoundedCornerShape(Radius.control),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Palette.Accent,
                                contentColor = Palette.OnAccent,
                            ),
                        ) { Text(if (busy) L10n.t("cmp.commit.busy") else L10n.t("gitop.commit")) }
                    }
                    // 部分勾选：说清这次只提交哪些（判据 partialCommitNote）
                    partial?.let { Text(it, style = Type.micro.copy(color = Palette.TextSecondary)) }
                    // 勾了文件名带逗号的路径：CLI 表达不出来，按钮已禁用，这里说清是哪一个、怎么办
                    commitSelectionCommaProblem(selected)?.let { bad -> Text("⚠ " + L10n.t("cmp.commit.commaInPath", bad), style = Type.micro.copy(color = Palette.AmberText)) }
                    // 本弹窗发起的 commit 失败回执：留在原地（mac「失败不弹走」）；
                    // 勾选里有带逗号的路径时上面已经说了，同一条回执不再叠一遍
                    if (commitSelectionCommaProblem(selected) == null) feedback?.let { fb ->
                        if (fb.op == "commit" && fb.project == project && !fb.ok) {
                            IconBox(FluentIcon.ErrorCircle, size = 14.dp, tint = Palette.AmberText)
                            Spacer(Modifier.width(Space.sm))
                            Text(
                                fb.text.trim().take(200).ifEmpty { "（引擎未给出原因）" },
                                style = Type.micro.copy(color = Palette.AmberText),
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
        }
    }
    }
}
