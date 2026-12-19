# v0.5 画布重构实现取证（2026-12-19）

> 对应设计稿：[`docs/ui-cmp/2026-12-19-canvas-redesign/`](../2026-12-19-canvas-redesign/README.md)
> 分支：`feat/canopy-desktop-v0.4`。本目录只存实现后的实拍/离屏取证，不改产品代码。

## 1. 真窗口实拍（`real/`）

Fluent 暗色主题，隔离配置 `XDG_CONFIG_HOME=/tmp/canopy-v5-cfg`（`app.skin=fluent`）；
引擎用本轮构建的 `../moongit/target/release/bin/main` 包装器（含 `git log --json`）。
`DISPLAY=:0` 下按**窗口 ID** 捕获（`import -window <id>`，非屏幕合成）；桌面会话确认未锁屏
（`LockedHint=no`）后才发送交互点击，点击全部落在这个应用窗口内。窗口默认 **1270×830**，
并重设到设计稿标称 **1600×1000** 重拍展开态（展开态为 95% 适配：画板 920×620 + 子组件 316×620）。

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

样本数据是测试 fixture（fake engine），不是用户仓库内容；真实仓库口径见第 1 节。

## 3. 14 套主题对比度体检（`theme-samples/`）

`CANOPY_SKIN_AUDIT_PAGES=project CANOPY_SKIN_AUDIT_PROJECT=gameflow` 对整页（含外壳/侧栏）逐皮肤离屏渲染：

- 14 套皮肤 × 128 段文字 = **1792 段文字，冲突（<3.0）0**，偏弱（3.0–4.5）**25**；
  偏弱分布：fluent 0 / glass 0 / liquid 0 / neo 6 / clay 3 / neobrutal 0 / brutal 2 / y2k 0 / frutiger 0 /
  skeuo 2 / vernacular 1 / aqua 2 / aero 5 / minimal 5。
- 修复前同一页：冲突 26、偏弱 161（新画布引入了 9.5–11sp 小字与把语义基色当文字色、半透明空态底等问题）。
- 处理：画布与子组件文字统一提到 ≥12sp（多数 12sp / 行高 15–16），文字从 `TextTertiary` 提升到
  `TextSecondary`，Git 小栏目 hash 改用 `AccentText/DeepText`（不再用基色），无 AI 空态改用不透明
  `BgBase` 底，筛选计数加 SemiBold，操作记录/文档堆/脉搏/执行轨道补足内边距与页脚行高。
- 产物：`theme-samples/<skin>-project.png`（14 张 1024×768）、`summary.txt`、`report.tsv`。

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
  3) `buildGitTree` 强制 `lane = 0`：`gitTreeLanesFollowParentageAndKeepRefKinds` 红。
  三处均已恢复并比对原文件一致。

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
  10–12，文档行 21/4，脉搏格内边距 8/2，执行卡 74（内边距 8）。
- 子组件：316×620，位于展开场景 1262×660 的右列（画板 y=32、子组件 y=32，走线走廊 262 / 630，
  routeY=20，xEdge=子组件左侧 12，端口 y=43）；头 12 内边距，脚 12/8/12，正文 12/8，一律不贴边。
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
