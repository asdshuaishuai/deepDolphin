# v0.5 画布重构实现取证（2026-12-19）

> 对应设计稿：[`docs/ui-cmp/2026-12-19-canvas-redesign/`](../2026-12-19-canvas-redesign/README.md)
> 分支：`feat/canopy-desktop-v0.4`。本目录只存实现后的实拍/离屏取证，不改产品代码。

## 1. 真窗口实拍（`real/`）

Fluent 暗色主题，隔离配置 `XDG_CONFIG_HOME=/tmp/canopy-v5-cfg`（`app.skin=fluent`）；
引擎用本轮构建的 `../moongit/target/release/bin/main` 包装器（含 `git log --json`）。
`DISPLAY=:0` 下按**窗口 ID** 捕获（`import -window <id>`，非屏幕合成）；桌面会话确认未锁屏
（`LockedHint=no`）后才发送交互点击，点击全部落在这个应用窗口内。窗口默认 **1270×830**，
并重设到设计稿标称 **1600×1000** 重拍展开态（单面板展开态 95% 适配：画板 920×620 + 子组件 316×620；
多面板按场景总宽自动适配：2 面板 75%、3 面板 62%）。`01/02` 已换成本轮多面板/间距复核构建的实拍。

- `real/01-main-1270.png` — 默认窗口尺寸主画板：左列 RAIL 206 / PORTAL 116 / NOTE 86 / STAMP 56，
  中列操作记录 352×500（6 行 + 底部 GIT·最新提交小栏目 + 底栏），右列无 AI 时执行轨道收成 84 高，
  STACK / PULSE 各 196；所有卡片文字距卡片边缘留 10–14dp 内边距，页脚与边框间距 ≥ 10dp。
- `real/02-main-1600.png` — 1600×1000 主画板（115% 适配，画板 920×620 完整居中）。
- `real/03-git.png` — 点击操作记录标题右 Git 胶囊 → 右侧展开 Git 操作子组件（工作区摘要、
  提交改动…、Pull / Push / Fetch / Stash / Unstash、最近 Git 行为、说明），连线从胶囊右缘经
  630 走廊上行绕过画板顶部进入子组件左端口；工作区摘要与 `有改动` 状态同源（原始 dirty 计数）。
- `real/04-commit-form.png` — 子组件内「提交改动…」二级表单：类型 chips（docs/feat/fix/chore/refactor）、
  标题、说明、提示、底部「提交并记录」；不实际输入/提交，未写仓库。
- `real/05-git-tree.png` — 点击 `完整 Git Tree ↗` → Git Tree 子组件：真实引擎 `git log --json` 返回的提交
  （2 条，main 分支），SVG 等价 Canvas 提交图（节点/选中琥珀光环）、message/refs/tags/hash/author/time。
  引擎未提供命令时该子组件会降级显示分支头快照并给出原因（不伪造树线）。
- `real/06-doc-single.png` — 点击 STACK 的 README.md 行 → 受管文档同步视图（gameflow 当前只有 1 份受管
  文档；真实正文由引擎 docs 输出，README 内含表格横向可滚动），顶部固定同步标签条 + 同步计数。
- `real/07-op-detail.png` — 点击非 AI 操作行（深更新）→ 操作详情子组件（仓库/分支/动作/结果/提交数 + 说明）。
- `real/08-brief.png` — 点击 NOTE「生成说明 →」→ 项目说明子组件（范围、关注点 chips、生成后行为、
  将读取的引擎事实：受管文档/操作/提交/脉搏）；不点击「开始生成」，未触发 AI 任务。
- `real/16-multi-doc-git.png` — 1600×1000：点 README.md 行展开文档同步子组件后**不关闭**，再点操作记录
  标题右 Git 胶囊 → 同一仓库同时并排打开 2 个子组件（文档 y=357 / Git y=357，各 316×620，间距 16），
  文档连线（青）从 STACK README 行经右列直连，Git 连线（琥珀）从 Git 胶囊经板顶走廊折入第二面板端口；
  75% 适配完整居中，两个面板各有自己的关闭按钮与焦点描边；工作区「1 修改 / 0 未跟踪」与操作记录同源。
- `real/20-resize-before.png` / `21-resize-mid-drag.png` / `22-resize-after.png` — 真窗口（xdotool 真鼠标事件流，
  71% 缩放）：拖角点前 316×620 面板 → 拖拽中（内容冻结在起点尺寸，外框实时跟随，右缘 1204→1232→1264、
  底缘 716→738→755，与鼠标 60×36px 位移 1:1；缩放锁定 71% 不变）→ 松手后内容按新尺寸重排。
- `real/23-installed-resize-before.png` / `24-installed-resize-mid-drag.png` / `25-installed-resize-after.png` —
  **安装版**（`~/.local/opt/canopy`，1600×1000，79%）：文档面板右下角拖 80×64px——拖拽中外框右缘
  1514→1554、底缘 870→902 跟手（内容冻结在起点尺寸，右侧/底部先留白），松手后右缘到窗口边、底缘
  870→934（+64，1:1），内容按新宽度重排（表格列与路径文字全部展开），缩放全程锁定 79%。
- `real/17-multi-three.png` — 在上述 2 面板状态再点 `完整 Git Tree ↑` → 3 个面板并排（文档 / Git / Git Tree，
  场景 1926×660 → 62% 适配）；Git Tree 面板显示真实引擎 `git log --json` 的 2 条提交与分支头快照
  （main + HEAD → main，无虚假树线）。随后按真实 Esc 关闭焦点面板（Git Tree），回到 2 面板 75%。

## 2. UI 测试取证（`ui-fixture/`）

`DesktopCanvasUiTest` 在 1440×900 离屏 Compose 场景（1:1 展开态：画板 920 + 子组件 316）渲染
`DesktopCanvasPage`，引擎换成本轮测试临时生成的 Python stub（只回 `status/docs/git log` 固定样本，
不碰真实仓库与配置），用于真实仓库里造不出来的多文档同步与 Agent 权限态：

- `ui-fixture/09-doc-sync.png` — 受管文档同步视图同时打开 README.md / AGENTS.md / CLAUDE.md 三份；
  CLAUDE.md 缺失显示专用占位（缺失 ≠ 空文件）；顶部 sticky 标签显示状态点，底部「3 份同步打开」计数。
- `ui-fixture/10-doc-sync-claude.png` — 点击 CLAUDE.md 标签后列表滚动定位到缺失章节（高亮该标签）。
- `ui-fixture/11-agent-waiting.png` — 执行记录 2 张紧凑卡（等待权限 / 运行中）；点开等待权限卡片展开
  Agent 子组件：步骤条（3/4 步 · 等待写入权限）、竖向时间线、内联权限盒（允许一次 / 本任务始终允许 / 拒绝）、
  最近日志、停止按钮；主画板同时显示「操作记录 AI 行 → 执行卡」常驻细线 + 「执行卡 → 子组件」活动连线。
- `ui-fixture/12-agent-running.png` — 点击「允许一次」回传 `allow_1` 给 `AcpPermissionCenter` 后：状态转为
  运行中、摘要 3/4 步正在执行、时间线第 4 步为写入文档、显示「已允许一次」结果条。
- `ui-fixture/13-git-ui.png` / `14-commit-form-ui.png` / `15-git-tree-ui.png` — 同一 fixture 下 Git 操作、
  内联提交表单与 Git Tree（4 提交、2 泳道、合并/分叉曲线、tag v0.2.0、feat/unified-login）。
- `ui-fixture/16-multi-panel.png` — 不改测试树、同一 1440×900 离屏上下文：文档同步面板保持打开时点
  Git 胶囊，文档 + Git 两个子组件并排同时存在（79% 适配），各有一条活动连线，两个独立关闭按钮；
  断言随后只关文档面板，Git 面板仍保留。
- `ui-fixture/18-resize-doc.png` — 文档同步面板按「最大适配」默认 560×720 打开，且右下角手柄被鼠标
  拖拽 +200/+120 后面板跟着变大（反向拖拽受最小尺寸钳制）；判据见第 10 节。
- `ui-fixture/17-long-labels-en.png` — 英文 locale + 超长分支/ref 压力样本（`feat/unified-login-with-an-
  extremely-long-branch-name`，首条提交 refs 同名前缀）：Git 操作摘要 `feat/unifie… Dirty 2 modified /
  1 untracked`（分支省略可见、计数完整）、Git Tree 摘要 `feat/uni… 4 commits 2 branches Newest first`、
  提交行 ref 标签 `HEAD → fea…` 限宽省略、执行轨道标题 `Executions 1 Derived from the ope…` 带省略号。

样本数据是测试 fixture（fake engine），不是用户仓库内容；真实仓库口径见第 1 节。

## 3. 14 套主题对比度体检（`theme-samples/`）

`CANOPY_SKIN_AUDIT_PAGES=project CANOPY_SKIN_AUDIT_PROJECT=gameflow` 对整页（含外壳/侧栏）逐皮肤离屏渲染：

- 本轮最新（多面板补充轮，2026-12-19 23:30 重跑，`CANOPY_SKIN_AUDIT_SETTLE_MS=2600`）：
  14 套皮肤 × 128 段文字 = **1792 段文字，冲突（<3.0）0**，偏弱（3.0–4.5，`summary.txt` 口径）**27**；
  偏弱分布：fluent 0 / glass 0 / liquid 0 / neo 5 / clay 3 / neobrutal 1 / brutal 3 / y2k 0 / frutiger 1 /
  skeuo 2 / vernacular 1 / aqua 2 / aero 5 / minimal 4。
- 历史对照：`f31057f` 轮为冲突 0、偏弱 25；更早修复前同一页冲突 26、偏弱 161（新画布引入了 9.5–11sp
  小字与把语义基色当文字色、半透明空态底等问题）。
- 处理：画布与子组件文字统一提到 ≥12sp（多数 12sp / 行高 15–16），文字从 `TextTertiary` 提升到
  `TextSecondary`，Git 小栏目 hash 改用 `AccentText/DeepText`（不再用基色），无 AI 空态改用不透明
  `BgBase` 底，筛选计数加 SemiBold，操作记录/文档堆/脉搏/执行轨道补足内边距与页脚行高。
  多面板补充轮复测发现顶栏面包屑分隔符 `/` 在 neo 皮肤下离屏估色 2.96（判为冲突）；它是会被读到的
  文字，颜色由 `TextTertiary` 升为 `TextSecondary`，复测 neo 3.4（偏弱）、14 套冲突归零。
- 产物：`theme-samples/<skin>-project.png`（14 张 1024×768）、`summary.txt`、`report.tsv`（已替换为本轮产物）。

## 4. 门禁与负控

- 禁用缓存全量：`gradle jvmTest --rerun-tasks --no-build-cache` → **500 项，499 passed / 1 skipped / 0 failed**
  （1 skipped = 需 `CANOPY_SKIN_AUDIT` 环境变量手动触发的 `SkinContrastAudit`，已在第 3 节单独执行）。
- 新增判据：`DesktopCanvasLogicTest`（布局/槽位/场景几何/连线路由/操作记录聚合与排序/执行记录步骤/
  文档同步状态/Git 状态与提交表单/Git Tree 泳道与边/分支头快照/项目说明事实）与
  `DesktopCanvasUiTest`（多文档同步、标签定位、Agent 权限/运行态、Git/提交表单/Git Tree，含可选取证截图）；
  `DesktopV4Test` / `DesktopV4InteractionTest` 更新到新布局与展开式权限卡。
- 负控（临时改判定→判据真红→恢复）：
  1) `DesktopLogic.kt` 无 AI 执行轨道高度 `84 → 96`：`canvasLayoutPinsThreeColumnsAndNoAiCollapse` 红（line 103）；
  2) `DesktopCanvasLogic.kt` 右列判定阈值 `840 → 999`：`wireRoutingUsesDirectCurveForRightColumnAndGutterForLeftCenter` 红（line 183）；
  3) `buildGitTree` 强制 `lane = 0`：`gitTreeLanesFollowParentageAndKeepRefKinds` 红；
  4) `openPanel` 临时把 `openChildren` 写成 `listOf(child)`（退回单活动面板）：
     `DesktopCanvasUiTest.docSyncAndGitPanelsRenderAndCapture` 在「打开 Git 面板后文档面板应仍然保留」
     真红；恢复原文件后复跑通过；
  5) `PulseCell` 临时去掉 `.fillMaxWidth()`：同一 UI 判据在「四个脉搏格应等宽铺满各自半列」断言真红，
     实测宽度 `[47.15, 74.75, 60.95, 60.95]`；恢复原文件后复跑通过；
  6) `DesktopCanvasChildren.kt` 把 Git 摘要的分支组弹性布局还原成旧的 `widthIn(max = 96.dp)` 写法：
     `DesktopCanvasUiTest.longBranchAndRefLabelsDoNotOverflowChildSummaryRows` 在「Git 计数标签不应被
     长分支名/英文文案截断」真红（实测计数宽 47px，要求 ≥120px）；恢复后通过；
  7) `RefChip` 去掉 `widthIn(max = 88.dp)`：同一判据在「长 ref 标签应限宽省略」真红（实测宽 199.2px）；
     恢复后通过。
  七处均已恢复并比对原文件一致。

## 5. 引擎依赖（已实现）

Git Tree 的父子关系与 refs 需要结构化 git log。本轮在引擎仓 `../moongit/src/cli/cli.cj` 增加只读命令：

```
cambium git log <project> --json [--limit N]
→ { project, ok, branch,
    branches: [{ name, current, head }],
    commits: [{ hash, short, author, date, subject, parents[], refs[] }],
    truncated }
```

`cjpm build` 通过并在真实仓库验证（`gameflow` 2 条 / `vtest` 1 条 / `--limit 1` 时 `truncated=true`）。
客户端 `Engine.gitLog` → `GitLogPayload` 消费该契约；`tests/resources/fixtures/git_log.json` 来自该命令真机输出，
并纳入 `EngineMirrorDriftTest` fixtures 档。旧引擎没有该命令时 `GitTree` 子组件会显示原因并退回
分支头快照（`branchHeadSnapshot`），不伪造提交树。

## 6. 布局与排版契约（实现值）

- 画板世界 **920×620**（`CANVAS_W/H`）：左边距 24；三列 **232 / 352 / 256**（列距 12 / 20）；内容顶 76、高 500。
- 左列：UPDATE 206 / GRAPH_PORTAL 116 / BRIEF 86 / STAMP 56（12 间距铺满 500）。
- 中列：OPS 352×500：标题行 40 + 筛选 22 + 间距（4/8）+ 操作行 46/4（最多 6 行不滚动即满）+ 8 +
  Git 小栏目 74（内部 4+16+2+2×22+8）+ 8 + 页脚 16；内边距左右 14 / 上 12 / 下 12。
- 右列：AGENT_LANE 206（无 AI 收 84），DOCS / PULSE 各 135（无 AI 各 196）；卡片内边距 12 /
  10–12，文档行 21/4，脉搏格内边距 8/2，执行卡 74（内边距 8）。PULSE 四格各 `fillMaxWidth()` 铺满
  自己的半列（仅 `weight(1f)` 只分高度、不补宽度，格宽会跟着文字长度一宽一窄对不齐），2×2 等宽等高。
- 子组件：每个 316×620 并排于画板右侧，间距 16（`canvasScene(N)`：首面板 x=946，其后每 +332；
  场景宽 946+N×316+(N-1)×16 = 1262/1594/1926…，高 660；画板 y=32、子组件 y=32，走线走廊 262 / 630，
  routeY=20，xEdge=子组件左侧 12，端口 y=43，第 i 个面板的端口在 `children[i]` 左缘）；头 12 内边距，
  脚 12/8/12，正文 12/8，一律不贴边。
- 字号：画布与子组件最小 12sp（标题 13–14sp，数值 15sp）；角色文字/语义墨走 `*Text` 令牌，
  不再用 `Accent/Deep/...` 基色当文字色。

## 7. 已知边界

- 真窗口只覆盖 Fluent 暗色（其余 13 套以离屏 14 主题体检 + 样张为准；子组件展开态跨皮肤未逐套实拍）。
- 文档同步子组件里 README 的宽表格在 316 宽面板内横向滚动（沿用既有 `MarkdownText` 表格渲染），
  窄屏下右侧列需横向滑动；不伪造/改写文档内容。
- Agent 等待/运行态真窗口需配置可用 AI 通道或本机 ACP 会话才能自然触发，本环境未配置，故用
  `DesktopCanvasUiTest` 的同一 `DesktopCanvasPage` 组合树 + 测试 fixture 取证；权限回传断言校验了
  `optionId=allow_1`。
- 引擎命令已写入 `../moongit` 并构建，但客户端仓库不包含引擎源码；旧版已安装引擎需更新后才会有
  `git log --json`。

## 8. 多面板 / 平移缩放流畅度 / 尺寸复核（2026-12-19 追加）

用户反馈三件事：卡顿、同一仓库应能同时打开多个面板、以及「组件与文字尺寸/间距修复没做」。
第三点先说明口径：用户附的 20:44 截图是 `f31057f` 之前的旧窗口；间距/字号修复本身已随
`f31057f` 提交（第 3、6 节），本轮用新构建重新实拍了 `real/01`、`real/02` 供核对——画板标题完整/
居中、操作记录底栏「共 6 条 · 仅本仓库」与 STACK/PULSE 底边距均为 12dp 以上、无压边与裁切。
本轮实际改动如下：

- **多面板**：`openChildren: List<ActiveChild>` 取代单 `activeChild`；`ActiveChild.panelKey` 按类型身份
  去重（`doc` / `git` / `gittree` / `brief` / `op:<id>` / `agent:<runId>`），点击未打开来源追加、
  点击已打开来源更新并聚焦，关闭只移出自身；`scene.children[i]` 按序并排（见第 6 节）；
  `canvasWire(..., panelIndex)` 每条活动连线落到 own panel 的左缘端口；`focusedKey` 决定描边亮度，
  Esc 先收焦点面板、否则收最近面板；`activeDoc`/`activeRunIds` 仍按 key 从列表派生（文档同步仍只有
  一个面板，切另一份文档只更新内容）。UI fixture 取证 `ui-fixture/16-multi-panel.png`，真窗口取证
  `real/16-multi-doc-git.png`（2 面板）/`real/17-multi-three.png`（3 面板）。
- **流畅度**：旧实现把 `zoom/pan/viewport` 放在 composition 的 `mutableStateOf` 里，拖拽/滚轮每帧触发
  整棵画布树重组。现改为 `zoomState/panState/viewportState` State 对象：只在 `graphicsLayer` 块、
  两处 `pointerInput` 回调、页头 `zoomPercent` 小域（仅读 viewport/zoom，不读 pan）里读 `.value`；
  平移/滚轮只失效图层与绘制，不再重漫画布子树。子面板入场 `Animatable` 同样只在 `graphicsLayer`
  里读 alpha/translationX。`DesktopCanvasLogicTest` 守住 `sceneGeometry/sceneScale/sceneZoomAtPoint`
  的纯逻辑几何（视口适配、居中、限幅、以指针为锚缩放）；真窗口交互验证拖拽起点/缩放按钮/适配。
- **尺寸/间距复核**：本轮只改多面板场景与焦点描边，组件内部尺寸/字号沿用第 3、6 节修复后的契约；
  新构建再跑 14 主题 project 页对比度体检：**1792 段文字，冲突 0，偏弱 27**（并修掉 neo 面包屑
  `/` 的 2.96 冲突，见第 3 节），并重拍真窗口 1270/1600 主画板与多面板实拍确认小面板缩放后文字/页脚
  仍不贴边。
- **门禁**：`gradle jvmTest --rerun-tasks --no-build-cache` **500 项，499 passed / 1 skipped / 0 failed**
  （同上，1 skipped 为手动体检）；多面板负控见第 4 节第 4 条，真红后恢复。
- **PULSE 格子尺寸修复（用户二次实拍指出）**：用户截图红框里左上「1 分支」、右下「100% 覆盖率」等
  四个脉搏格宽窄不一、边缘对不齐。根因是 `PulseCard` 里 `Column(Modifier.weight(1f))` 只把主轴高度
  分给两行，`PulseCell` 自己没有 `fillMaxWidth()`，于是每格宽度随自身文字长短收缩（`1 分支` 窄、
  `2 近期提交` 宽、`100% 覆盖率` 宽）。修复：`PulseCell` 加 `.fillMaxWidth()` 并挂稳定 `testTag`，
  四格均分左右半列；`DesktopCanvasUiTest` 新增判据断言四格宽度差 ≤1px、左右列左缘对齐、上下排顶缘/
  高度一致；负控去掉 `fillMaxWidth()` 后判据真红（实测四格宽 47.15 / 74.75 / 60.95 / 60.95）。重拍真窗口
  `real/01`、`real/02`、`real/16`、`real/17` 与 `ui-fixture/09–16`，PULSE 四格等宽对齐。
- **边界**：同仓库多面板上限未设硬上限，只受场景宽度与 25% 最小缩放限制——面板过多时需平移查看
  （提示条已写明「拖动空白平移画布 · 点击内容可在画板展开多个子组件 · Esc 收起最近面板」）；
  同类型唯一面板（文档 / Git / Git Tree / 说明各 1 个），Op 详情与 Agent 可按来源同时多个；
  子组件跨皮肤展开态仍以离屏体检+样张为准。

## 9. 类似尺寸/溢出问题复查（2026-12-20）

用户指出 PULSE 四格宽度错位后要求复查同类问题。按「固定宽高容器里塞多段文本/标签的行与格」核对
主画板与六个子组件，并补英文 locale 压力样本（`17-long-labels-en.png`），发现并修复 5 处：

- **Git 操作摘要行**：316 面板内边距 12 后摘要卡内宽 276；旧写法分支组 `widthIn(max=96)` + 状态标签 +
  Spacer(weight1) + 计数，英文 `2 modified / 1 untracked` 约 136px、`Changes present` 标签约 100px，
  合计超出后计数被挤到 47px 宽裁切、分支可能被挤成 0 宽。改为：分支组 `Row(Modifier.weight(1f))`
  占左侧，组内分支名 `weight(1f, fill=false)` + ellipsis（过长省略但保留可见段），状态标签紧随；右侧
  计数固定不收缩（`testTag git-summary-counts`，断言宽 ≥120px 且落在行内）。英文标签压缩为
  `Dirty / Clean / Unknown`、板头 Git 胶囊 `git · %d mod / %d new`（中文不变）。
- **Git Tree 摘要行**：旧写法分支名无省略 + 两枚标签 + Spacer + 排序文案全不收缩，英文
  `Parentage · newest first` 下标签/分支被挤掉。改为左侧 `Row(Modifier.weight(1f))` 内含分支名
  （`weight(1f, fill=false)` + ellipsis）+ 提交数/分支数标签，右侧排序文案固定；英文 `tree.order`
  压缩为 `Newest first`；判据断言分支/排序都在行内且分支保留 ≥35px 可见段。
- **Git Tree 提交行 ref 标签**：`CanvasTag` 增加可选 `modifier` 并对文字补 Ellipsis；`RefChip` 限宽
  `widthIn(max = 88.dp)`，长 ref（如 `HEAD → feat/...`）省略而不把提交标题挤成 0 宽或顶出面板；
  判据断言所有 ref 标签宽 ≤90px（负控去掉限宽实测 199.2px 真红）。
- **执行轨道标题行**：英文 `Derived from the operation log` 比中文长一倍，旧写法无 Ellipsis 且未占满
  剩余宽度会被静默裁切。改为 `Box(Modifier.weight(1f), contentAlignment = CenterEnd)` 包住派生说明，
  `maxLines=1, overflow=Ellipsis` 靠右；判据断言其落在标题行内且 `TextOverflow.Ellipsis`。
- **文档状态标签映射**：`DocsStackCard` 把 EMPTY 误标成 `docMissing`（「缺失」）、UNREADABLE 显示 `?`；
  `DocSyncSection` 把 UNREADABLE 误标成 `doc.title`（「受管文档」）、EMPTY 标签与 meta 重复显示
  「（空文件）」。新增四语言键 `cmp.d4.canvas.doc.emptyTag`（空文件/Empty/空檔案/空ファイル）与
  `cmp.d4.canvas.doc.unreadableTag`（不可读/Unreadable/不可讀/読み取れません）；逻辑层新增
  `docSyncStateTagKey(state)` 统一状态→标签键（`DesktopCanvasLogicTest` 断言），两处视图共用；
  EMPTY 的 meta 置空不再重复。`L10nTest` 守四表键集一致。
- **判据与取证**：新增 `DesktopCanvasUiTest.longBranchAndRefLabelsDoNotOverflowChildSummaryRows`（英文
  长分支/长 ref 压力场景，断言摘要计数/排序/分支/ref/执行轨道标题边界与省略）与
  `DesktopCanvasLogicTest.docSyncStateTagKeysSeparateMissingEmptyAndUnreadable`；负控见第 4 节 6/7，
  另 PULSE 负控见 5。禁用缓存全量 **502 项，501 passed / 1 skipped / 0 failed**；`ui-fixture/09–16`
  已按本轮构建重跑截图更新，新增 `ui-fixture/17-long-labels-en.png`。本轮只动布局/文案与测试，
  未改色值/字号/主题令牌，14 主题对比度沿用 2026-12-19 23:30 结果（1792 段，冲突 0、偏弱 27），未重跑。
- **边界**：复查范围限 v0.5 画板与六个子组件；其他页面（偏好/里程碑/综合预览）未逐行复查；英文压缩
  文案只改 en/ja 表（zh/zh-TW 保持原词），日文仍沿用英文回落。

## 10. 面板自由拖拽调尺寸 + 文档最大适配（2026-12-29）

用户要求：画板里文档相关的面板要「最大适配」，且所有面板都能自己拖大小。实现与取证：

- **全面板可拖拽调尺寸**：每个子面板右缘（E）/ 底缘（S）/ 右下角（SE，带斜纹握把 + 对应光标）都是
  拖拽手柄；手柄在面板层消费事件（画板平移的 detectDragGestures 因事件被消费自动退出），dragAmount
  除回 density 写回场景跨度。跨度存 `panelSpansState`（`Map<panelKey, CanvasPanelSpan>`），只在
  子面板层 / 场景布局 / 绘制期读——拖拽过程只重组子面板层 + 活动连线，主画板与平移缩放不受影响
  （与 zoom/pan 同一性能纪律）。钳制 `280×380 – 1200×1600`（`canvasPanelSizeClamp`）。
- **场景随跨度生长**：`canvasScene(panelCount, panelSpans)` 按每面板跨度排布（x 逐面板累加，
  不再固定 316 步进），场景宽 = 画板 + Σ宽 + 间距，场景高 = max(画板高, 最高面板) + 边距；
  `sceneScale / sceneGeometry / sceneZoomAtPoint / canvasWire` 全部增加 `panelSpans` 参数——
  连线端口、适配缩放、工具条百分比都跟手。
- **文档面板最大适配**：受管文档同步面板默认 `560×720`（`canvasPanelDefaultSize(isDoc)`），
  README 的三列表格（列最小 120dp）在内容区整幅放下，不再靠横向滚动看不全；表格本身保留
  `horizontalScroll` 兜底更宽文档。用户还能拖到 1200×1600 继续放大。
- **判据**：`DesktopCanvasLogicTest.canvasSceneRespectsPerPanelSpansAndClamps`（自定义跨度矩形/场景
  宽高、过小钳制到下限、矮面板不缩场景高度、钳制函数边界、文档默认尺寸）与
  `wireAndGeometryFollowPanelSpans`（连线端口/几何/锚点缩放随跨度）；
  `DesktopCanvasUiTest.docPanelOpensMaxFitAndPanelsResizeByDrag`（默认 560×720、拖角点 +200/+120
  跟手加宽加高、反向拖拽受钳制收窄）。负控：手柄 onDrag 置空 → 拖拽后仍是 560×720，判据红；恢复后绿。
- **「原地颤动」根因（用户三轮反馈后定位，两个独立 bug 叠加）**：
  1. `detectDragGestures.onDrag(change, dragAmount)` 的 `dragAmount` 是**本事件增量**，不是从起点累计的量。
     旧实现每帧写「起点尺寸 + 本帧增量」，真实鼠标一次拖动来几十上百个细小事件，面板永远只被设成
     「起点 + 最后一两像素」——怎么拖都只原地颤动。测试框架此前通过是因为它把位移合成为极少量事件。
     修复：手柄自己把增量累计到当前跨度（`dragCurrent`）；UI 判据改成逐事件发 20 步（每步 3×2px）。
  2. 拖拽期间有效缩放走「按内容适配」重算：面板跨度每变大一点、适配比例就变小一点，屏幕上的面板
     只按占比缓慢变化（负控实测：拖 60px 屏幕只长 36px，继续拖会饱和）。修复：拖拽起手把有效缩放
     锁成绝对值（`scaleLockState` → `sceneGeometryAtScale`），并用 `scenePanForOffset` 把画板左上角
     钉在起拖位置——面板屏幕尺寸 = 跨度 × 锁定缩放，跟鼠标 1:1；松手后保持（「适配」才清锁重算）。
  负控：① 不锁缩放 → 拖 60px 屏幕只长 36px，判据红；② 不累计增量 → 20×(3,2)px 事件后屏幕只长
  3.3px，判据红；两处恢复后绿。真窗口 `real/20–22`。
- **性能（拖拽帧）**：子面板抽成按 `panelKey` key 的独立重组域（`CanvasChildPanelItem`，参数全稳定），
  拖拽帧里未被拖的面板整体跳过重组；主画板与冻结内容各自加独立绘制层（`graphicsLayer()`），外框
  逐帧变大时它们的显示列表走缓存不重录；拖拽中内容冻结、松手重排一次。
- **文字与边距**：PORTAL 两条链接与卡片内容左缘对齐（去掉多余 4dp 缩进）、间距统一 12dp、上下各留
  4dp，不再贴说明文字与卡片底边；操作记录底栏底部留白 12→16dp（多出的 4dp 从底栏上方间距 8→4 等量
  换回，Git 小栏目位置不变、6 行操作仍完整）；新增纯函数 `opsFooterRect` 与判据
  `operationFooterKeepsBreathingRoomAboveTheCardEdge`。
- **拖拽体验返修（用户两轮反馈：先卡顿、后「轮廓在动面板不动」）**：初版「拖一步写一次跨度」每帧
  全文重排 + 整场重测量，掉帧；二版改「虚线轮廓 + 松手提交」不卡了，但拖拽时面板不动、松手才定格，
  被理解为「无法缩放」（松手落在窗口外时提交也会丢）。终版与拖窗口边框同体验：**外框逐帧实时跟随
  鼠标（跨度实时生效），拖拽中的面板内容锁在起点尺寸**（`frozenSpansState`，拖拽帧不做全文重排），
  松手解冻、按最终跨度重排一次；`resizePanel` 对相同跨度跳过写入。拖拽中尺寸已生效，松手落在
  窗口外也不丢；UI 判据不变（松手 settle 后断言尺寸）。
- **门禁**：禁用缓存全量 **507 项，506 passed / 1 skipped / 0 failed**（本轮累计新增 5 判据）；
  取证 `ui-fixture/18-resize-doc.png`。首轮门禁曾红在两处 live-engine 判据
  （`dendro check` / MCP canonical tools）：今日重装把 12-15 捆绑引擎（有 dendro）换成了
  只有 `git log` 的旧基线构建。修复：把 `git log` 提交 cherry-pick 到引擎实际运行线
  `feat/embed-ocr-delegate`（worktree `/tmp/moongit-wt/embed-ocr`，Cambium 0.3.0，含 dendro +
  canonical MCP + git log），cjpm build 后装回 `~/.local/libexec/cambium/`（旧二进制备份
  `cambium.bin.bak-20261229-pre-gitlog-rebase`）并重打包安装；`dev` 分支保持 = origin/dev。
  真实窗口取证：`real/18-doc-maxfit.png`（文档面板默认 560 宽，表格整幅）、
  `real/19-doc-resized.png`（xdotool 拖角点后面板放大）。
- **边界**：跨度按 panelKey 记忆，关闭再打开同一面板保留用户尺寸（切仓库重置）；面板拖大不自动
  重置缩放，可用工具条「适配」；主画板卡片仍按设计稿固定尺寸，不做拖拽（面板指画板内展开的
  六类子组件）。

## 11. 主画板可拖拽等比缩放 + 贴边文字 12dp（2026-12-30）

用户：「主面板也要可以放大缩小；所有贴边文字都和边缘存在至少三个单位的间隙」。单位 = 本仓 4dp 网格，
三个单位 = 12dp。

- **主画板调尺寸（等比、不拉伸）**：画板内是固定 920×620 的三列构图，宽高锁死 920:620——拖右缘只有宽
  跟鼠标、拖底缘只有高跟鼠标、拖角点取相对位移更大的一边定倍率（`canvasSheetScaleFromDrag`），
  另一边按比例跟着走；范围 0.6–2.0（552×372 – 1840×1240）。三枚手柄（右缘 / 底缘 / 右下角斜纹握把）
  与子面板同一套 `PanelResizeGrip`，同一把绝对缩放锁：左上角钉在起拖位置、屏幕尺寸 1:1 跟手、页头
  缩放百分比不变；内容固定按 920×620 排版再由绘制层等比放大（文字按最终倍率重新栅格化，不糊），
  拖拽不重组主画板卡片树。「适配」按新画板尺寸重算。
  `ui-fixture/20-sheet-resized.png`：拖角点 +160×100px、再拖右缘 +80px 后的画板（左上角不动，
  底部长出窗口的部分可平移 / 适配收回）。安装版真窗口 `real/26-installed-sheet-before.png`
  （拖前：缩一档到 104%，画板 949×638；新边距已生效：NOTE 顶 12、Git 小栏目标题顶 12、脉搏格左右 12）。
  拖拽实拍（安装版，xdotool 真实事件流，屏幕解锁后按三重校验补拍）：`real/27-installed-sheet-mid-drag.png`
  （按住角点拖到一半）、`real/28-installed-sheet-after.png`（松手）。像素量测：画板左上角钉在 (442,256) 不动，
  尺寸 949×638 → 1053×709（宽高比 0.672 → 0.673，锁死 920:620），页头缩放始终 104%；**按住期间**
  （27）就已经是最终尺寸——外框逐帧跟手，不是松手才定格。鼠标斜向位移 (+140,+70) 时按「相对位移更大的
  一轴」定倍率，这次是高度轴胜出，所以高度 +71 与鼠标 1:1、宽度按比例 +104；另测右缘手柄纯水平 +100px，
  宽度精确 +100（1:1）。
- **贴边文字 ≥ 12dp**（卡片 / 面板 / 带描边信息盒的边框到文字）：主画板 NOTE 卡 86 → 94（上下 8/10 → 12，
  RAIL 206 → 198 等量让出）、执行轨道 / 文档堆 / 脉搏上 10 → 12、Git 小栏目 74 → 82（标题上 4 → 12、
  左右 8 → 12；标题行 40 → 36 与行区下间距 8 → 4 换回，6 行操作仍完整）、操作行 / RAIL 行 / 文档行 /
  脉搏格 / 执行卡 / 最新提交行左右 12；子面板头尾 12、滚动区上下 12、各类描边盒 12、Git 操作行与
  分支头行 40 高。chip（胶囊 / 标签 / 筛选片）与固定高度密排行（操作行 46 / 文档行 21 / 最新提交行 22）
  的纵向保持——中列 500 高预算下 6 行可见是硬指标。
  `ui-fixture/19-edge-insets.png`（主画板整体，NOTE / Git 小栏目 / 脉搏格 / 操作记录均按新边距）；
  `09–18` 全部按本轮边距重拍。
- **判据与负控**：`sheetResizesByDragLikePanelsKeepingAspectRatio`、`edgeTextKeepsTwelveDpFromCardBorders`
  （在真实组件树上量文字到边框的距离）、`sheetScaleGrowsSceneMovesChildrenAndWiresProportionally`、
  `sheetScaleFromDragLocksAspectRatioOnTheDominantAxis`、`gitMiniKeepsTwelveDpHeaderInsetWhileSixRowsStayVisible`。
  负控：摘掉 `resizeSheet` 的状态写入 → 拖拽判据红；Git 小栏目上内边距改回 4 → 贴边判据红；
  `canvasScene` 无视倍率 → 几何判据红；恢复后绿。
- **门禁**：禁用缓存全量（`--no-daemon jvmTest --rerun-tasks --no-build-cache`）**512 项，511 passed / 1 skipped / 0 failed**（1 skipped = 只手动触发的 `SkinContrastAudit`）。
- **取证纪律（本轮踩坑两次，都要记住）**：锁屏判定不能只看 `loginctl show-session -p LockedHint`——
  本机 DDE 锁屏面前端（`org.deepin.dde.lock`，override-redirect 全屏窗）已经盖在最上层时 logind 仍回报
  `LockedHint=no`，据此发出的点击全部落进锁屏。第二次改查 dde-lock 窗口，又只查了 `xwininfo -root -tree`
  里的**第一个**同名窗口（0x3600083，160×160 辅助窗，未 viewable），漏掉真正盖屏的 0x3600013，
  等待脚本误判「已解锁」后又发了一轮鼠标事件。两轮都是纯鼠标（点击 / 拖拽，**无任何键盘输入**，没有字符
  进过锁屏密码框），三张截图逐字节相同证明 Canopy 没收到任何事件。正确做法（后续真窗口取证的硬前置）：
  ① `xwininfo -root -tree | grep dde.lock` 列出的**每一个** dde-lock 窗口都不是 `IsViewable`；
  ② `xdotool getmouselocation` 报告的 WINDOW 就是目标窗口（先把指针移到目标窗口内一点再查）；
  ③ `LockedHint=no`。三者任一不满足 → 零键鼠，只按窗口 ID 取图（`import -window` 不受锁屏影响，
  本轮 `real/26` 就是这样取到的）。

## 12. 一窗一份 + 适配可读下限 + 点击定位 + 放大/还原（2026-12-30）

用户实拍（1600 宽窗口、四扇窗、画布缩到 60%）：「用户看什么都很模糊，太小了」；要求：画布自适应大小、
选中后面上有放大/还原标记、一个子面板只放一个元素（多份文档是多扇窗，不是一个窗里上下滚动）、
点主画板的元素能定位跳转到对应面板。

- **适配有可读下限**：`fitScaleFor` 下限从 0.25 提到 `SCENE_READABLE_MIN_SCALE = 0.85`——「适配」最多缩到 85%，
  再放不下就靠平移（滚轮 / 拖空白），不再把整张画布缩成蚂蚁。手动缩小（滚轮 / 减号）不受限。
  同理开窗时把倍率锁在当前值：场景每多一扇窗，「按内容适配」就会把倍率往下拽一点。
- **一窗一份文档**：`ActiveChild.panelKey` 的 DOC 键改为 `doc:<文件名>`，点 STACK 卡的不同行开出不同的窗；
  文档窗只渲染 `active.doc` 这一份（标题就是文件名，顶部一行「共 N 份受管文档 · 只读 / 已同步 x/N」），
  标签条与「全部文档上下堆叠滚动」取消。面板里点到别的文档 = 再开一扇 / 定位到已有的那扇。
  STACK 卡高亮所有已打开的文档行。
- **点击 = 定位**：`openPanel` 对已打开的键不再重复开窗，而是 `locatePanel`——`scenePanToShowRect` 算出把那扇窗
  平移进视口的 pan（260ms 动画，只平移不改倍率）；画板和这扇窗一起放得下时定位的是「画板 + 窗」整段
  （点完还能接着点画板上的下一个元素），放不下才只定位窗本身。新开的窗同样在下一帧定位。
- **放大 / 还原**：面板头部与主画板头部各有一枚自绘的放大标记（`MaximizeGlyphButton`）。
  面板放大 = `MaximizedPanelOverlay`：盖在整个舞台上、不随场景缩放、按 100% **重排**（行宽与可见行数随窗口变——
  这才是「自适应大小」）；主画板放大 = `sceneGeometryForRect` 连同边距铺满舞台居中（≤1.5 倍，构图不变）。
  放大态下其余元素不渲染、平移缩放手势让位，Esc 先还原再关窗；同一枚标记变成「还原」。
- **「适配」放不下时贴左上角**：场景比视口宽时（被可读下限截住），`fit()` 把场景左上角对到边距处而不是居中——
  居中会把主画板的左半边（RAIL / NOTE 那一列）切到视口外，用户按「适配」想找回画板却找不到。真窗口实拍时
  发现（`real/31` 适配后画板左列消失），补的；判据「适配后画板宽度 ≥ 775px（920×85%≈782）」。
- **判据**：`DesktopCanvasLogicTest`：`fitNeverShrinksBelowReadableMinimum`、
  `panToShowRectKeepsBoardWhenTogetherTheyFitElseShowsThePanelAlone`、`geometryForRectFillsViewportWithMarginAndCenters`、
  `docPanelKeyIsPerFileSoDocsOpenOneWindowEach`；`wireAndGeometryFollowPanelSpans` 改钉「宽场景停在 85% 靠平移」。
  `DesktopCanvasUiTest`：`clickLocatesOpenPanelAndMaximizeFillsStage`（两份文档两扇窗、倍率 ≥ 85%、点击定位到
  视口右侧与画板并排、放大铺满舞台且其余窗不渲染、还原回原宽、主画板放大倍率变大再还原），
  `docSyncAndGitPanelsRenderAndCapture` 改为「README 窗里不该堆着 AGENTS / CLAUDE 的章节」。
  负控：适配下限改回 0.25 → 两条红；定位不带画板上下文 → 红；文档键不分文件 → 红；开窗不定位 → 红；
  适配改回居中 → 红（第一条负控曾因增量构建跑旧字节码而假绿，`--rerun-tasks` 后真红——门禁必须禁缓存又一条实证）。
- **取证**：`ui-fixture/09-doc-sync.png`（85%，画板 + README 窗并排，窗头有放大标记）、`10-doc-sync-claude.png`
  （第二扇窗 CLAUDE 缺失占位）、`21-locate.png`（点 README 行定位：画板 + 窗整段并排）、
  `22-maximized-doc.png`（文档窗放大铺满舞台、100% 重排）、`23-maximized-board.png`（主画板放大 127%）。
- **边界**：窗多了以后画布是可平移的宽场景，定位到远处的窗后画板会移出视口，要再点画板上的元素先点「适配」
  （画板贴左上角完整回来）或平移回来；放大态的文档窗按 100% 重排，但字号不变（不提供放大字号）；`--paths` 等引擎侧无关。
- **门禁**：禁用缓存全量 **518 项，517 passed / 1 skipped / 0 failed**（1 skipped = 只手动触发的 `SkinContrastAudit`）。
- **真窗口实拍（安装版，1600×1000，xdotool 真实事件流，三重锁屏校验）**：`real/29-v6-board-before.png`
  （画板 115%，头部右上角有放大标记）、`30-v6-one-doc.png`（点 README 行：85%，画板 + README 窗并排，
  窗头有放大 / 关闭标记）、`31-v6-two-docs.png`（再点 AGENTS 行：第二扇窗，倍率仍 85%，AGENTS 窗被单独定位）、
  `32-v6-fit-aligns-board.png`（「适配」：画板贴左上角完整回来）、`33-v6-locate-readme.png`（再点 README 行：
  画板 + README 窗整段并排，没再开新窗）、`34-v6-maximized-doc.png`（README 窗放大：铺满舞台、100% 重排，
  表格列随宽度展开）、`35-v6-maximized-board.png`（主画板放大：129% 铺满舞台，头部标记变成「还原」）。
