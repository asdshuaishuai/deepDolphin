# Canopy — Compose Multiplatform 客户端

> Cambium 引擎的桌面客户端（Kotlin + Compose Multiplatform，桌面 JVM），承接 `archive/bui`
> 的能力口径；旧 mac 基准（历史参照见 `next/cmp`）已随平台目录从本分支移除。
> 2026-12-18 起本分支 `feat/canopy-desktop-v0.4` 只保留这份跨平台客户端（`client/`），
> 能力面按 [PLATFORM-CHARTER.md](../PLATFORM-CHARTER.md) C1–C11 对齐——能力必须一致、交互 UI 自由。
> 引擎访问唯一通路：`cambium <命令> --json` CLI 子进程，**没有 HTTP、没有 FFI**。
> 分批执行手册（计划/红线/判据纪律）见 [PLAN.md](PLAN.md)。

## 状态（2026-12-19）

- 工具链：**Kotlin 2.5.0 / Gradle 9.8.1 / Compose Multiplatform 1.13.0 / Ktor 3.3.3 / compose-webview-multiplatform 1.9.40（钉住，2.0.3 有 WebView 布局回归）**；
  仓库已带 Gradle Wrapper，构建脚本默认走 `./gradlew`。
- 判据门禁绿：`gradle jvmTest --rerun-tasks --no-build-cache` → **559 项，558 passed / # Canopy — Compose Multiplatform 客户端

> Cambium 引擎的桌面客户端（Kotlin + Compose Multiplatform，桌面 JVM），承接 `archive/bui`
> 的能力口径；旧 mac 基准（历史参照见 `next/cmp`）已随平台目录从本分支移除。
> 2026-12-18 起本分支 `feat/canopy-desktop-v0.4` 只保留这份跨平台客户端（`client/`），
> 能力面按 [PLATFORM-CHARTER.md](../PLATFORM-CHARTER.md) C1–C11 对齐——能力必须一致、交互 UI 自由。
> 引擎访问唯一通路：`cambium <命令> --json` CLI 子进程，**没有 HTTP、没有 FFI**。
> 分批执行手册（计划/红线/判据纪律）见 [PLAN.md](PLAN.md)。

## 状态（2026-12-19）

- 工具链：**Kotlin 2.5.0 / Gradle 9.8.1 / Compose Multiplatform 1.13.0 / Ktor 3.3.3 / compose-webview-multiplatform 1.9.40（钉住，2.0.3 有 WebView 布局回归）**；
  仓库已带 Gradle Wrapper，构建脚本默认走 `./gradlew`。
- 判据门禁绿：`gradle jvmTest --rerun-tasks --no-build-cache` → **551 项，550 passed / 1 skipped / 0 failed**
  （1 skipped = 只手动触发的皮肤对比度体检；体检需另行执行，且它读环境变量、不是任务输入——换环境变量必须
  `--rerun-tasks`，否则 UP-TO-DATE 直接跳过）。门禁脚本读的是 test-results XML，增量构建下会读到陈旧结果——
  当证据用的数字必须来自禁用缓存的那次。体检现有 `dashboard / board / milestones / confidence / patchcheck / settings /
  project / richtext` 八页；`richtext` 页是文档渲染样板（不依赖本机引擎）：14 套主题 44 段文字**冲突 0、偏弱 0**。
- **文档渲染多色化（2026-12-31）**：Markdown 与各类文件按角色取墨，颜色只在 `ui/RichInks.kt` 一处查，且只取
  换肤时保底过对比度的**文字级**令牌；语法墨逐皮肤派生（皮肤自己的七个语义色在 11 套皮肤里撞色：撞色的角色转色相，
  落定后按 4.5:1 保底——`RichInkTest` 逐皮肤钉）。零依赖词法器 `ui/Syntax.kt` 覆盖 29 种语言 / 格式（无损契约：
  tokens 接回去逐字等于原文）。Markdown：四级标题四色、行内代码底片、引用竖线、自排表格、嵌套列表四色圆点、
  自绘任务框、围栏代码按语言着色；整份文件按格式分派（`DocumentText`）：`.md` 彩色 Markdown、`.csv/.tsv` 表格
  （300 行上限如实说明）、其余按扩展名 / 文件名着色（`Dockerfile` `Makefile` `.env` 等按整名），认不出的语言原样等宽。
- **留白纪律（2026-12-31）**：用户第三次实拍指出文字贴边（红框圈着 PORTAL 卡链接行与卡片底边）。上一轮把「三个
  单位」读成 12dp，且行高按标称行高算——12sp 的字在这套字体里实排 17dp 高，写 12 的留白落到真实只剩 10–11。
  现行：**外框 24dp**（卡片 / 面板 / 画板 / 舞台的边框到文字）、**内框 12dp**（卡内带描边或底色的行 / 格子 / 信息盒），
  控件不计、无描边的文字链接照外框量。判据不再逐处钉：容器挂语义类别 `D4Edge`（`FRAME / INNER / CONTROL`），
  `textKeepsItsDistanceFromEdges` 在真实组件树上**逐个文字**找最近的边框容器量四边距离，并抓「不在滚动视口里却被裁」，
  没挂类别即违规；覆盖主画板（有 / 无 AI 记录）、放大态与全部子面板（文档 / Git / 提交表单 / Git Tree / 操作详情 /
  项目说明 / Agent 权限盒），常驻对照证明它红得了。行高全部从文字实排高度重推（操作行 60、文档行 44、执行卡 78…），
  画板 **992×820**（256 / 376 / 280，正好 7 行操作）、标准面板 340×820。判据先红（94 处）后绿（0）。
  **同日铺到全部页面**（`ShellSpacingTest`）：顶栏 / 侧栏 / 内容条按「条」12，页面容器、卡片、弹层 24，固定高度的卡随内容
  重排（KPI 124 / 仓库卡 192 / 里程碑卡 136 / 顶栏 42），中英文各量一遍。
  详见 [PLAN.md](PLAN.md)「留白纪律」「留白纪律·外壳」。
- **v0.5 画布重构（2026-12-19）**：仓库任务画布改为三列白板（初版 920×620：232 / 352 / 256，现 992×820：256 / 376 / 280）；
  中列整列为「操作记录」主面板（更新 / 文档 / Git / AI 聚合 + 筛选计数 + 底部 **GIT · 最新提交**
  小栏目 + 底栏），右列无 AI 时执行轨道收成 84 高、STACK/PULSE 各 196，有 AI 时为 206 + 两卡轨道
  与 135/135；点击内容一律不弹窗，在画板右侧 316×620 就地展开关联子组件并用 SVG 等价 Canvas 连线
  （右列直连弧线；左/中列经 262/630 走廊上行绕板顶）；受管文档改为 README/AGENTS/CLAUDE 三份同栈
  同步视图（sticky 标签跳转 + 缺失占位）、Git Tree 读引擎 `git log --json`、Git 操作内联提交表单、
  Agent 执行记录改为操作记录派生的紧凑卡（权限在展开的 Agent 子组件内签署）、项目说明子组件；
  文字统一 ≥12sp 并加强所有卡片/子组件内边距与页脚行高；14 主题对比度体检 0 冲突。
  同一仓库支持同时并排打开多个子组件（`openChildren` 按 `panelKey` 去重、场景宽随面板数增长、
  每面板独立连线/关闭按钮与焦点、Esc 收焦点/最近面板）；平移/缩放/视口状态改为 State 对象只在
  `graphicsLayer`/指针回调/页头缩放小域读取，拖拽与滚轮不再重漫画布子树；PULSE 四格 `fillMaxWidth()`
  等宽铺满半列（修掉格宽随文字长短一宽一窄的错位）；复查同类问题修复 Git/GitTree 摘要行长标签
  挤占（分支省略、计数/排序/ref 完整可见）与执行轨道英文省略号、文档状态标签映射（空文件/不可读）；
  画板内子面板全部支持右缘/底缘/角点拖拽调尺寸（280×380–1200×1600，跨度按 panelKey 记忆），
  受管文档面板默认 584×920「最大适配」，README 表格整幅可见。主画板同样可拖右缘/底缘/角点调尺寸
  （**等比** 0.6–2.0：画板内是固定构图，宽高锁定不拉伸；与子面板同一把缩放锁，1:1 跟手）。
  **交互模型 v0.6（2026-12-30）**：「适配」有可读下限 85%（不再把画布缩成 60% 的蚂蚁，放不下靠平移）；
  一窗一份文档（多份文档 = 多扇窗）；点主画板元素 = 定位跳转到对应窗（不重复开窗）；面板与主画板头部有
  放大 / 还原标记——面板放大铺满舞台按 100% 重排，主画板放大铺满舞台（≤1.5 倍）。
  详见 [PLAN.md](PLAN.md)「v0.5 画布交互模型 v0.6」与 `docs/ui-cmp/2026-12-19-canvas-v5/`。
- **v0.4 跨平台客户端重构（2026-12-18）**：新桌面外壳（顶栏菜单/引擎状态/齿轮偏好 + 工作台侧栏：搜索 /
  综合预览 / 里程碑 / 仓库列表 / 状态条）；综合预览承接 KPI 数字滚动与里程碑进度环、时间窗活跃、语言/提交构成、
  需要处理、Agent 线程、里程碑与虚拟化仓库预览卡，「添加 / 扫描仓库」在页头；仓库详情改为内容区任务画布
  （更新轨道 / 图谱入口 / 项目说明 / 更新回执 / Agent 线程 / 文档堆 / 仓库脉搏 / 最近日志，支持平移缩放）；
  里程碑双栏与表单复用；偏好改为窗口内模态（Agent 与执行 / 外观 / 通用 / 开源感谢），设置不再占主导航。
  Agent 列表只剩一份：首项内置 `Canopy Agent`（默认），其后本机 ACP 探测结果；旧 `ai.agentBackend` /
  `ai.systemAgentId` / `ai.systemAgentAllowSwrites` 迁移到 `agent.default`；Koog 只出现在开源感谢的许可证归属。
  ACP 探测以官方注册表 v1.0.0 快照（资源 `acp-registry.json`，46 个 Agent，binary/npx/uvx 分发）为准：
  解析 PATH / npm 全局 / `~/.npm/_npx` 缓存里的真实启动入口（不联网自动安装），并行握手
  initialize → session/new；本机实测已检测到 7 个（4 个就绪：Claude Agent / Command Code / MiniMax Code /
  Qoder CLI；Codex 需登录；Cline 缺平台二进制、pi ACP 缺 pi 可执行，均显示引擎/进程原因）。偏好内提供 46 条
  ACP 注册表目录（搜索、检测状态、安装方式；不自动安装）。
  ACP stdio 后端实现 initialize → session/new → session/prompt、session/update 流式事件与
  session/request_permission 权限（只读默认 / 每次询问在画布确认 / 允许写操作）。14 套主题走令牌 + 皮肤签名
  （Y2K/Aero 铬面饰条、粗野硬投影、玻璃光泽、画布底纹等）；减少动效覆盖应用开关与系统偏好（`SystemMotion`）。
  旧 UI 文件与源文本守卫保留、新根在 `Main.kt` 就绪分支接入；详见 PLAN.md「v0.4 跨平台客户端重构」。
- **v0.4 完成度审计补缺（2026-12-18）**：补齐批量浅/深更新入口（操作菜单，走既有确认与结果面板）、
  定时更新设置（偏好通用页复用 `SchedulePane`）、Git 五操作（画布页头菜单：pull/push/fetch/stash/unstash +
  提交单）、文档正文阅读（文档堆点开原生 Markdown sheet）、分支/合并建议（仓库脉搏物件）、项目群 AI 说明；
  AWT 快捷键桥接新外壳（Ctrl+1/2/3/4/7/8 导航、Ctrl+, 偏好、Ctrl+F 聚焦侧栏搜索），画布改为拖动/无修饰
  滚轮平移 + Ctrl/⌘ 滚轮光标锚点缩放（纯函数几何 + 绘制期动画）；移除死代码与重复 ACP 探测函数；活点脉冲 /
  卡片悬停 / 彩纸都改为绘制期读动画值且减少动效完全静止。图谱 `GraphPages / GraphEmbed / HtmlWebView`
  相对基线零改动、沿用原整页 GraphPage 接线与 confidence/patchcheck 初始模式。禁用缓存全量
  **485 项，484 passed / 1 skipped / 0 failed**；详见 PLAN.md「v0.4 完成度审计与补缺」。
- **v0.4 收尾（2026-12-18）**：综合预览的「添加 / 扫描仓库」改为 v0.4 定制 `DesktopScanSheet`
  （复用既有路径三态/逐项推导/聚合披露纯函数与 CMP 自绘目录选择器，扫描进行时标题下绘制期扫描光束，
  减少动效退化为静态条）；ACP 注册表目录每项新增「复制安装命令」按钮（只复制不自动安装包）。
- **图谱嵌入回归修复（2026-12-18）**：Compose 1.13 升级把 `compose-webview-multiplatform` 升到 2.0.3 后，
  图谱页 WebView 的 `onSizeChanged` 不再触发（整页空白，旧/新外壳一致）；固定回 1.9.40 后同环境
  `webview-laid-out → graph-webview-loaded → WEBVIEW_SCALE` 正常，图谱页继续按旧 CMP 路径渲染。
  禁用缓存全量 **485 项，484 passed / 1 skipped / 0 failed**。
- **v0.4 内部逐页对齐设计稿（2026-12-18 第二轮）**：按用户「标题栏无所谓、内部必须一样」要求把外壳与
  三个页面内部逐项对齐设计稿（上一轮 36/46/188 等旧尺寸已被取代）：顶栏 38dp、内容条 48dp（面包屑 +
  跳转/操作胶囊 + 默认 Agent 胶囊 + 刷新）、侧栏 232dp（<1080dp 收窄 176dp，首尾字母头像 / 状态点 /
  底部状态条）、偏好栏 180dp + 模态 866×610（开启时底层外壳 `blur(8dp)`）、综合预览右栏 292dp /
  KPI 86dp / 仓库卡 174dp、里程碑卡 100dp + 详情 292dp、画布世界 900×620 新物件布局。综合预览重排为
  页头 / 四 KPI（里程碑进度环右置）/ 两列仓库卡（4 枚自适应任务 chip + 5 格任务条 + 页脚）/ 右栏三卡 /
  底部语言分布与近 7 天活跃柱；里程碑改为分段桶 + 仓库下拉 + 左卡右详情；画布重写为
  RAIL/PORTAL/NOTE/STAMP + 双 Agent 线程（内联权限卡）+ STACK/PULSE/LEDGER；偏好重做为 4 列 14 张材质
  缩略卡（`ThemePreview` 逐主题重画）、2 列 10 张开源许可卡、内置 Agent 展开卡 + 模型渠道子页；
  `Panel/Inset/RowSurface` 与 `Radius.panel/overlay/controlLg` 令牌化，14 套 `D4SkinFlavor` 去重；
  随后按用户「加强圆角」要求再提一档：Fluent 面板 14dp / 模态 20dp / 胶囊控件 12dp / 新增 `Radius.tile` 8dp，
  直角皮肤保持 0，并重拍全部实拍证据。
  修掉 translucent 主题画布嵌套叠白导致的对比度冲突、窄窗白板被父约束截断（`requiredSize`）、12sp 行高
  裁切。页面数据均以引擎披露为准（不伪造里程碑完成项/图谱快照/线程进度）；14 主题最终体检 3388 段文字
  **0 冲突**（93 段 3.0–4.5 小字边界）；真窗口实拍与 14 主题样张更新到 `docs/ui-cmp/2026-12-18-canopy-v4/`。
  禁用缓存全量 **485 项，484 passed / 1 skipped / 0 failed**（`DesktopV4Test` 21 条 + 权限卡内联 UI 交互 1 条）；
  详见 PLAN.md「v0.4 内部逐页对齐设计稿」。
- 与设计稿的有意偏差（后续者不要当 bug 修）：
  - 窗口装饰沿用 OS 原生标题栏；顶部菜单栏仍是原生应用菜单（用户明确标题栏无所谓）。
  - 缺字段遵守「不回落 0 / 不伪造」：里程碑无完成项比例 → 显示截止/创建以来提交/tag 状态，不写假 `0 / 3`；
    图谱入口无单仓库快照时间与置信度 → 写「热力图与结构图独立全页」，不编造 68 分；线程无进度字段 →
    不确定进度条，不写假 52%；无 Agent 线程时显示设计空态（权限卡由 pending 真实驱动并有 UI 判据）。
  - 图谱入口保留代码图谱 / 架构图两个独立页链接（设计稿只画一个「打开全页」，两图谱都必须可达）。
  - 内置 Canopy Agent 的模型渠道/API Key 配置收进次级子页「模型渠道与密钥」（复用 AiSettingsPane 与安全
    存储）；写入权限瓦片写回 `ai.systemAgentAllowWrites`。
  - 仓库卡宽 <360dp（窄窗）任务 chip 自动换短文案避免省略号，≥360dp 使用设计完整文案。
  - 偏好是窗口内模态而非独立原生 Settings 窗口；ACP 注册表只探测与复制安装命令，不自动安装。
  - 12sp 最小字号守卫使小字比设计稿 10–11px 略大；93 段 3.0–4.5 偏弱项均为三级小字边界，0 冲突。
- 判据：禁用缓存全量 **485 项，484 passed / 1 skipped / 0 failed**（1 skipped = 只手动触发的
  `SkinContrastAudit`）；`DesktopV4Test` 21 条含尺寸钉死与 14 主题签名覆盖。
- 历史发行包（上一阶段）：`canopy_0.1.0_amd64-with-engine.deb`（109 MB，SHA-256
  `c54b79efeb7e730b42dfc194665d01aa728f8f5a9ca9829f2ce99d58faebb31d`）已在临时 HOME 完成安装与冒烟；
  本分支尚未重打安装包。
- 历史发行包（`next/cmp` 阶段）：`canopy_0.1.0_amd64-with-engine.deb`（109 MB，SHA-256
  `c54b79efeb7e730b42dfc194665d01aa728f8f5a9ca9829f2ce99d58faebb31d`）曾在临时 HOME 完成安装、
  jar/引擎/sidecar 一致性与打包态冒烟（`STARTUP_MS=1014`）：空仓库深更新成功创建四份规范文档，
  项目详情中的 README 以 Markdown 结构渲染。用户真实安装目录未热替换——当前有正在运行的 Canopy，
  最新包待该实例退出后同路径覆盖安装。
- 内置 agent（历史实现）：Koog 1.4.0 in-process + Cambium MCP 工具桥；v0.4 起设置页只暴露 ACP 单列表，
  旧三后端只作为未迁移安装的兼容路径保留。
- 本机安装的是用户级完整包 `~/.local/opt/canopy`（Canopy + Cambium 0.3.0 + OpenCodeReview 委托 sidecar），
  命令 `~/.local/bin/canopy`，菜单项 `~/.local/share/applications/canopy.desktop`；系统级 `/opt/canopy` 未安装。
  引擎源码分支为 `feat/embed-ocr-delegate`。旧的 `~/.local/libexec/cambium` 是开发期安装，打包态客户端不会优先用它。
- **品牌升级（2026-11-26）**：整个项目 **Sylva**；客户端 **Canopy**（包名 `canopy`、发行 deb `canopy_0.1.0_amd64-with-engine.deb`、
  安装路径 `/opt/canopy`）；引擎 **Cambium**；置信度 **Dendro**（引擎内的独立包）。客户端这边：
  Kotlin 包 `canopy.*`、窗口标题 / 侧栏 / 托盘 / 菜单 / 通知身份、图标资产名 `canopy.*` 全部跟上；
  引擎调用改教新写法（`cambium dendro gen|check|patch|merge`，旧写法引擎仍认）；引擎发现
  `CAMBIUM_BIN`（旧名 `MOONGIT_BIN` / `DEEPGIT_BIN` 兜底）→（打包态）自带完整引擎包 → 仓内构建
  → PATH（`cambium` / `moongit` / `deepgit`）→（开发态）本机安装的完整引擎包 → `~/.local/bin/cambium`；
  不完整的捆绑包（缺 OCR sidecar）跳过；
  嵌入声明改注入 `window.CAMBIUM_EMBED`（产物两个名字都读）。
  **已装机器的自动迁移**（`sysint/LegacyPaths.kt`，判据见 `LegacyPathsTest`）：`~/.config/deepDolphin →
  ~/.config/canopy`、`~/.cache/deepDolphin → ~/.cache/canopy`（WebView 原生包 400MB 在里面，不搬就得重下）——
  整目录改名、搬不动就继续用旧的；钥匙串的 key 先按新属性找、找不到按旧属性兜底；自启条目
  `deepdolphin.desktop` 在启动时换成指向当前客户端的 `canopy.desktop`（开发态入口不可用时不动）。
  ⚠️ 旧包 `deepdolphin` 不会自动卸载：装新包后请 `sudo apt remove deepdolphin`（或等价的包管理器操作）。
  （本机从没装过 deb——`dpkg` 里没有 `canopy` 也没有 `deepdolphin`；本机的客户端是免 root 的用户级安装，
  见「构建与运行 · 免 root 安装」。）
- **交互与动效批（2026-12-05）**：Fluent 层反馈（静置 / 悬停 / 按下，动画值只在绘制期读）、页面 / 弹层 /
  折叠区的进出场过渡、确认框升级为窗口级模态（整窗遮罩 + Esc + 红键持焦）、水波纹全局关、骨架画刷与
  时间解析两笔性能。按下色出处、时长曲线、预乘插值等收口在 `ui/Interactions.kt`；逐皮肤按下色保 4.5
  由 `MotionTest` 钉，像素级由 `InteractionUiTest` 量。真窗口逐帧数据与「Crossfade 不同版面互 fade 会叠印
  且冻结」的回归经过见 PLAN.md 本批一节。
- **UI/UX 与性能批（2026-12-17）**：安装并应用 `emilkowalski/skills` 的 design-engineering、动画审查、
  动画性能、worst-case、layout-shift 与 interruptibility 规约。近万模型目录改为过滤 + lazy 下拉；仪表盘 /
  看板 / 里程碑 / 详情 / agent 历史拆成稳定 key 的可见行；图谱 probe/render 串行，WebView 按加载代际
  丢弃旧完成事件；设置 IO 移出 composition；里程碑新建改响应式 sheet；工作条成为唯一更新入口；
  新增「减少动态效果」（`app.reducedMotion`）。真窗口截图与验证边界见 PLAN.md。
- **动作去重批（2026-12-17）**：全局刷新只保留菜单条右侧常驻按钮，浅/深更新只保留 WorkBar；
  操作菜单仅保留停止更新。仪表盘、看板、详情不再重复摆放刷新/更新；图谱页刷新只管重载已有产物。
  新增源码归属判据与真红负控，禁缓存全量 **414 项，413 passed / 1 skipped / 0 failed**。
- **macOS 动效对齐批（2026-12-17）**：按 SwiftUI `DSMotion` 收敛为 quick 120ms easeOut / standard 200ms easeInOut；
  页面、列表、Tab、disclosure、骨架不再做自定义动画，卡片不再上浮；sheet 只淡入淡出，agent transcript
  新增 200ms 自动滚动。仓库删除收进行尾三个点与右键共享菜单，必须再走确认框。禁缓存全量
  **418 项，417 passed / 1 skipped / 0 failed**。
- **深更新补齐与 AI 活动日志批（2026-12-17）**：深更新会直接创建缺失的 `README.md` / `AGENTS.md` /
  `AGENT.md` / `CLAUDE.md`，agent prompt 从引擎计划派生并保留 dry-run 草稿；定时深更新也走同一 AI 编排。
  原生 Markdown 增加嵌套/任务列表、Setext 标题、真表格、代码语言与横向滚动、图片链接、删除线等。
  「操作 → AI 操作日志」可查看深更新、图谱、说明与连通性测试的会话级事件；只读、脱敏、重启清空。
  客户端禁缓存全量 **436 项，435 passed / 1 skipped / 0 failed**。
- 图谱两页的**嵌入尺寸融合**（2026-11-26）：产物按拿到的视口排布（引擎侧：架构图泳道折行、热力图按区域选列），
  外壳这边把回执挪进页头、底部不再压条、把控件高 / 圆角令牌递给产物、窗口最小 960×640。详见 PLAN.md。
  客户端退回没有尺寸令牌的写法也不坏——产物那边每个变量都有回退值。
- 界面外观：设置 · 通用 ·「外观」内置 **14 套皮肤**（namethatui.com/styles 全风格，flat design 除外）——
  玻璃拟态 / 液态玻璃 / 新拟态 / 黏土拟态 / 新粗野主义 / Y2K / Frutiger Aero / 拟物皮革 / 远古网页 /
  Aqua / Windows Aero / 极简主义等，即点即换、settings.conf 持久化（`app.skin`）。
  文字与表面的对比度在换肤时保底（`ui/Skin.kt`：文字级语义色、四层表面模型、光泽预算；静置面三级文字
  7 / 6 / 5）；主文字的极性看主题色——浅色主题纯黑、深色主题纯白，容器上的前景只有纯黑 / 纯白两种，`SkinTest` 逐套守卫；另有只手动触发的离屏体检——`CANOPY_SKIN_AUDIT=<目录> gradle jvmTest
  --rerun-tasks --tests '*SkinContrastAudit*'`（需要显示器；再加 `CANOPY_SKIN_AUDIT_HOVER=1`、
  `CANOPY_SKIN_AUDIT_PRESSED=1` 会把每个可点节点的悬停 / 按下态也量一遍）——按语义树量每段文字的实际像素
  对比度：14 套 0 冲突；悬停 / 按下遍仅 aero 项目页悬停态红 / 绿字 2 处（基线同值，玻璃悬停底的存量边界）。
  **仓库与本地目录不改名**（2026-11-27 定）：两个仓库都开着 GitHub Pages，改名后 Pages 地址不跳转；
  `~/.deepgit` 也不动（用户定）。
  **基线**（2026-11-27）：`next/cmp` 包含本仓全部开发分支（`main`、`dev`、`next/bui`、`docs/agents-md-bootstrap`、
  `feat/deepin-engine-capabilities`）；`gh-pages` 是 Pages 的部署产物，不算开发分支。根目录的 `AGENTS.md`
  是这个仓库的协作指南（仓库形状、构建、约定、测试纪律）。
- 图谱两页依赖引擎产物的嵌入模式（0.3.0 开发构建）：引擎退回 0.2.x 时图谱照常出图，但是原样内嵌的样子。
- **真窗口实拍（2026-11-25，DISPLAY=:0，打包后的 deb 提取运行）**：截图与逐张说明见
  [`docs/ui-cmp/README.md`](../docs/ui-cmp/README.md)。此前入库的 48 张旧图已退役——其中
  至少 9 张截到的是 IDE 而不是本应用，还有「图谱页验证通过」的图其实是空白页。
- 图谱两页**首次真正显示**（2026-11-25 之前在本机从未渲染出内容，三层根因见 PLAN.md）。
- 引擎发现顺序与各端一致（EngineLocator.kt）：`CAMBIUM_BIN` → `MOONGIT_BIN` / `DEEPGIT_BIN`（旧名兜底）
  → **打包态**应用自带的完整引擎包（`$APPDIR/engine/bin/cambium-engine`，先于 PATH，避免被本机旧引擎顶掉）
  → 仓内构建 `../cambium/target/release/bin/main`（目录名 `cambium`/`moongit`/`moonGit` 都试）→
  PATH（`cambium`/`moongit`/`deepgit`）→ **开发态**用户级/系统级安装的完整包 → `~/.local/bin/cambium`。
  捆绑包必须完整（启动器 + `cambium.bin` + OCR sidecar），半残包直接跳过。

## 构建与运行

```sh
cd client
scripts/build.sh            # 编译（gradle build）
scripts/build.sh --test     # 编译 + 全量判据（jvmTest），末行 CMPTEST_SUMMARY，failed≠0 即失败
scripts/build.sh --run      # 编译后真窗口启动（需 DISPLAY）
scripts/run.sh              # 同上（gradle run）

scripts/package-device.sh   # 打发行 deb：客户端 + 捆绑引擎 + OCR 委托 sidecar（唯一的发行物）
scripts/install-user.sh     # 免 root 装到用户目录（只接受 *-with-engine.deb）；--uninstall 卸掉
```

依赖：JDK 21 + 仓库 Gradle Wrapper（9.8.1）；本机 JDK 由脚本自动定位，Gradle 首次运行自动下载 distributions。
KCEF/JCEF 在 JDK17+ 完成反射初始化所需的两条 `--add-opens` 已进 jpackage `--java-options`
与本地 `run` 任务（build.gradle.kts）。**门禁证据必须禁用缓存**（见上）。

**免 root 安装**（`scripts/install-user.sh`，不需要 sudo）：系统级安装是 deb（`/opt/canopy`）；没有 root
或不想动系统的机器，用这个把打好的 **with-engine** deb 装进用户目录——应用镜像 `~/.local/opt/canopy`、
启动器 `~/.local/bin/canopy`、应用菜单项 `~/.local/share/applications/canopy.desktop`（只对当前用户）。
安装前校验客户端、引擎启动器、真实二进制、OCR sidecar 四件齐全，缺一拒绝（裸 deb 不再接受）。
配置、缓存、引擎发现与系统级安装完全一样；以后系统级装了完整 deb（三件套齐全且引擎自检通过），
启动器自动改走 `/opt/canopy`；`--uninstall` 只卸这三样，不碰配置和缓存。

`CAMBIUM_BIN` / `DEEPGIT_BIN` 指向别的引擎构建时注意：`~/.cache/canopy/kcef/` 下的原生包
按引擎无关的固定版本安装（见 ui/JcefBundle.kt），与引擎版本无关。

## 功能面（侧栏导航 + 搜索框 + 仓库行；路由七页 + 跟仓库走的图谱两页）

| 页 | 内容 |
|---|---|
| **仪表盘** | 汇总概览 +「添加/扫描」开扫描单（路径三态判定 + 逐项目新增/已在册推导 + 三种「没扫完」分开说）；KPI 磁贴 / 语言分布 / 里程碑 / 活跃项目 + 筛选；Fluent 分层底 + hover reveal。全局刷新在菜单条右侧，更新在工作条 |
| **看板** | 按引擎 `branch.status` 原值分列（active/stale/idle/merged），不重算引擎已给的结论；采集失败单独「读不出」列；分支返回不全在页头披露「引擎返回 M/N」；列头计数与行数同源 |
| **里程碑** | 列表 + 新建（tag 自动达成/date/desc）+ 行内动作达成/重开/放弃/删除；删除/放弃必过确认框 |
| **项目详情** | 单项目三源（`status <名>` / docs / journal，失败不短路、逐源披露）+ git 白名单六操作（commit 带类型前缀选择 + ok/output 结果反馈，失败信息留住）；浅/深更新由 WorkBar 持有；入口按钮「代码图谱/架构图」打开仓库对应页面，页内显式 AI 生成 |
| **设置** | 四 tab：**通用（语言选择器 + 减少动态效果 + 自启动）**/ AI（models.dev 可搜索渠道与模型目录、API 兼容格式、每渠道 key、系统 agent）/ **自动化**（定时更新：间隔档 0/1/3/6/12/24 小时 + 浅/深轨道，写 settings.conf `update.*` 独立节、改完立即生效）/ **关于（四文档子 tab：关于/帮助/开源感谢/更新日志，四语言内容对位 mac DocsPages）** |

**代码图谱（热力图）/ 架构图**是跟着仓库走的独立页面（`Route.GRAPH` / `Route.ARCH`，
入口在各仓库详情页，不弹窗——用户定稿 2026-11-25；mac 是独立最大化窗口，此处不追 mac）：
两个图都由 Koog/系统 agent 按引擎 `skill graph` 的不同 playbook 调用工具生成，客户端不硬编码生成管线。
代码图谱默认基础 index-only 模式；可选「置信度评估」模式把置信度 + OCR + 补丁作为一个能力包执行。
架构图是独立功能，没有置信度开关。引擎产物经 JCEF WebView 直载（全应用仅有的两处 WebView）；
侧栏高亮所属仓库，页头「返回仓库」，底部回执条给版本/复用判定；产物路径进程内缓存，
再次进页先秒出旧图再后台核验（复用就不重载）。进页只读探测已有产物，没有产物时等用户显式点「AI 生成」。

- C2 周期轮询 5 分钟 + 手动刷新（AppModel.startPolling；refreshAll 逐源失败不短路）。
- 定时更新（自动化 tab）：AppModel 协程定时器，首轮延迟 10 分钟防启动即全量更新；与 mac
  差异如实：无守护进程，随应用存活、退出即停；系统通知/AI 简报未接。
- 仓库列表每行提供“三个点”操作菜单，也支持右键打开同一菜单；无效/不可读仓库也可移除。
  删除项不在行尾直接露出，点击后仍走窗口级确认，只删除引擎注册项，不删除磁盘仓库文件。
  删除当前正在查看的仓库时先回仪表盘，再刷新列表。
- 侧栏搜索：项目名 + 分支名大小写不敏感子串过滤，空结果两态分开说（本来就没有 ≠ 没匹配上），
  匹配时给「匹配 N / M 个仓库」行；Ctrl+F 聚焦搜索框。
- 窗口级快捷键（ShortcutMap 单点声明，与 mac 全表一一对应、⌘→Ctrl）：视图 Ctrl+1/2/3/7/8、
  当前仓库 Ctrl+4、设置 Ctrl+,、刷新 Ctrl+R、浅更新 Ctrl+Shift+U、深更新 Ctrl+Shift+Alt+D、
  停止更新 Ctrl+.、查找 Ctrl+F。**在 AWT 层统一接管**（ShortcutMap.AppShortcuts）：焦点在主画布、
  输入框、弹出的菜单还是图谱页的 WebView 里都一致生效——原先挂在 Compose 焦点链上，
  刚启动什么都没点、或被点的控件随即消失时快捷键全哑。
- 写操作纪律：每次写都留一行结果（✓/✗ 带原因），引擎调用全在协程 IO。
- 深链启动参数（C10 已接线）：`--section dashboard|board|milestones|confidence|patchcheck|project|graph|arch|settings`、
  `--project <名称>`（section 与 project 一次落地）；非法 section 宽容落 dashboard，不崩。
- **多语言（L10n）**：四语言 zh-CN / en / zh-TW / ja，键值表从 mac `L10n.swift` 脚本搬运
  （`client/scripts/gen_l10n.py`，504 键照搬不改写）+ CMP 特有键以 zh 为源补齐四语言
  （`ui/L10nCmpKeys.kt`，`cmp.` 前缀）；全部视图文案走 `L10n.t(key)`（语言是 Compose 状态，
  设置-通用切语言即时全界面生效）；语言存 settings.conf `app.language` 独立节，未配置时跟随
  系统语言、认不出缺省 zh-CN。已知边界如实：AI 层错误/提示词不本地化（mac AIClient 同口径，
  中文为诊断语言）；托盘 AWT 菜单标签在启动时定格（换语言重启后生效）。

## AI 层（客户端 AI，引擎 AI 无关）

- **models.dev 目录驱动**：随包 v2 chat 快照（328 provider / 9,813 model，投影后 2.8 MB）+
  `~/.cache/canopy/models-dev.json` 异步刷新；渠道、模型、端点与工具调用/推理/上下文/费用元数据都来自目录。解析器兼容 v1 与 v2；v2 的模型级 `api.<protocol>.base_url`
  直接决定兼容格式与端点，只有旧 v1 快照才按 npm/端点线索建议。设置页支持目录下拉与手填 model id，
  页面最底部保留自定义端点、模型与兼容格式；目录刷新失败继续使用快照并显示原因。
- **五种显式 API 格式**（`ai/Engines.kt`）：OpenAI Chat Completions、OpenAI Responses、
  Anthropic Messages、Gemini generateContent、Ollama 原生 `/api/chat`。格式由 metadata 声明/线索建议并
  显式持久化，不把 provider endpoint allowlist 写死在客户端；`/v1`、`/v1beta` 等版本段不会重复拼接。
  URL 只放行 `https://` 与精确回环 `http://127.0.0.1`/`http://localhost`/`http://[::1]`，错误体脱敏。
- **key 纪律**：key 按 provider 存 libsecret（`secret-tool` 子进程），自定义端点再按规范化 URL 哈希隔离；
  0600 文件兜底会在设置页明确标注。旧全局 key 只在启动时迁移到当时配置的 provider/endpoint，之后各渠道
  不再回退共享，避免把旧 key 发去错误端点。旧配置的空 `ai.baseURL` 也在启动时从目录迁移。
  `settings.conf` 只存 `ai.providerID/model/baseURL/apiFormat/customEndpoint`，保存只合并 `ai.*` 键；
  key 不回填明文。
- **agent 执行**：Koog 1.4.0 in-process + Cambium MCP 工具桥是内置后端；系统 agent 可探测并替换它。
  五种 API 格式都经统一 `AIEngine`（URL 策略、禁重定向、错误脱敏、Gemini functionCall/functionResponse），
  引擎 `agent capabilities` / MCP 注册表是工具能力唯一来源，客户端不写第二套 dispatch。
- **Markdown 渲染**：原生渲染（`ui/Markdown.kt`）：ATX/Setext 标题、段落、嵌套/任务列表、有序列表、
  引用、围栏代码（语言标签 + 横向滚动）、分隔线、真表格、粗体/斜体/删除线/等宽/链接/图片链接。
  AI 回答、帮助与关于文档、托管文档正文都走它——**WebView 只用于代码图谱与架构图两页**（用户定稿）。
- **AI 位置**：深更新文档同步、代码图谱可选置信度评估、独立架构图、里程碑；没有独立「AI 助手」入口。
  「操作 → AI 操作日志」是只读活动记录，不是助手入口；更新后的 AI 简报通知仍未接。

## 系统集成（C10，Linux 通用 freedesktop 机制，无 DDE 专属）

- 深链 `--section`/`--project` 已接线（Main.kt → SysInt.parseDeepLink）。
- XDG autostart 写盘（Exec 绝对路径整参数转义）在 sysint/SysInt.kt，界面开关已接线
  （设置「通用」tab，仅打包安装态可开）；notify-send 封装（缺席如实降级）有判据覆盖，
  界面开关未接线。
- SystemTray 常驻速览：已实现（X11 简版——AWT SystemTray 圆点图标 + 摘要行/打开面板/退出，
  摘要随 status 流推送，`dirty=null` 是读不出 ≠ 0；isSupported false 静默降级。
  mac MenuBarExtra 的弹窗项目行/迷你进度条不做，头注释标注形态差异）。

## 分发

- jpackage：deb / AppImage（build.gradle.kts nativeDistributions；Linux 菜单项 + 快捷方式）。
- JCEF 原生包**不随包分发**（约 217 MB）：首次打开代码图谱/架构图时下载到
  `~/.cache/canopy/kcef/jbr-21.0.4+8-631.2/`，只此一次；界面按阶段如实显示（定位/下载 xx%/
  解压/安装/启动），连续 30s（解压安装阶段 180s）无进度才判停滞，后台装完自动切上。
  不可用时页面如实给原因 + 引擎产物路径（可手动打开）。
- **原生包钉死版本、从 JetBrains CDN 下载**（ui/JcefBundle.kt）：KCEF 的默认下载追
  JetBrainsRuntime 的「最新」release，而 Maven 上的 Java 绑定是定版的——实测 2026-11-23
  下到 Chromium 150 的 JBR 25，原生按名字找 `CefRequestContextSettings`，旧绑定里没有，
  加载真实 URL 必崩（ClassNotFoundException → SIGSEGV）。钉的是与绑定同源的
  `jbr_jcef-21.0.4-linux-x64-b631.2`（222 个公共 org.cef 类逐类比过成员签名，native 全同）；
  GitHub 上旧 release 的二进制已被清掉，所以走长期保留的 cache-redirector CDN。
  目前只钉了 linux-x64；其它平台退回 KCEF 默认下载（未验证）。
- 已知代价：这台机器走 IPv4 到 CloudFront 只有约 200 KB/s（IPv6 通时 12 MB/s），首跑下载
  十几分钟；原生包随 deb 内置可免掉这次下载，但包体 +217 MB——取舍待定。

## 代码结构（按磁盘）

```
src/jvmMain/kotlin/canopy/
  Main.kt                 入口：窗口 + 引擎探活 + 侧栏外壳（七路由 + 图谱两路由 + 搜索框）+ 深链接线
                          + 退出兜底（关闭钩子 4s 不退就 halt——CEF 钩子在浏览器异常时会一直等）
  engine/Engine.kt        引擎命令封装：读（status/dashboard/milestone list/docs/journal/tools/
                          graph confidence/patchconf）写（milestone、git 六操作、update/deep/
                          全部、scan/add/remove、render index/arch、patchconf merge）
  engine/EngineLocator.kt 引擎发现 + 探活（version）+ 子进程执行（超时强杀；runMerged/runSplit）
  engine/Models.kt        --json 契约模型（kotlinx.serialization；缺键=契约过旧的口径）
  engine/EngineStub.kt    判据用引擎桩（必填校验在引擎调用之前）
  ai/AiModels.kt          协议形状 + ApiFormat + ai.* conf 合并纪律
  ai/ModelCatalog.kt      models.dev 快照/缓存解析与刷新（零 UI 依赖）
  ai/Engines.kt           五种 API 格式 + 工厂（URL 白名单、版本段拼接、失败原因）
  ai/KoogAgentBackend.kt  Koog single-run agent + 引擎 MCP 工具桥
  ai/AgentCore.kt         UI 历史/取消到 AgentBackend 的适配层
  ai/AiOperationLog.kt    有界会话 AI 事件存储、typed sink 与 key/token/URL 脱敏
  sysint/SysInt.kt        notify-send 封装 + XDG autostart + 深链解析（纯函数可测）
  sysint/TrayQuickView.kt SystemTray 托盘速览（X11 简版；isSupported false 静默降级）
  ui/Design.kt            设计系统（Fluent 暗色令牌 Palette/Type/Space/Radius/Motion + 滚动条容器）
  ui/Icons.kt             Fluent System Icons 图标体系（字体随包，字形按像素渲染成位图缓存）
  ui/Buttons.kt           Fluent 按钮体系（Material3 Button 的同签名替身、FluentButton/IconButton/Pivot）
  ui/Controls.kt          Fluent 输入控件（文本框/菜单/菜单项的 Material3 同签名替身、下拉选择框）
  ui/Markdown.kt          原生 Markdown（嵌套/任务列表、真表格、代码围栏、行内富文本）
  ui/DeepUpdatePrompt.kt  深更新 agent prompt：文件/区域清单从引擎计划派生
  ui/AiActivitySheet.kt   只读 AI 操作日志弹窗（筛选、展开、清空；无输入/发送）
  ui/AppModel.kt          数据编排（每源一份 LoadState；路由；写操作留结果；C2 轮询；定时更新；AI 日志）
  ui/DashboardView.kt     仪表盘（hero 双轨更新 + KPI/语言/里程碑/活跃 + 扫描单入口 + 时间窗筛选）
  ui/BoardView.kt         看板（引擎状态分列；读不出单列；分支不全如实披露）
  ui/MilestonesView.kt    里程碑（CRUD + 破坏动作确认）
  ui/ConfidencePages.kt   置信度/补丁结果区（作为代码图谱可选评估包复用，无独立侧栏入口）
  ui/GraphPages.kt        代码图谱/架构图两页（跟仓库走的路由页；render 回执解析 + 产物缓存）
  ui/HtmlWebView.kt       JCEF 装载状态机 + WebView 组件（量到真实尺寸再装载；经 navigator）
  ui/JcefBundle.kt        JCEF 原生包钉版（版本/下载源/平台表）
  ui/DashScope.kt         仪表盘派生文案纯函数（KPI/筛选/里程碑卡）
  ui/ProjectDetailView.kt 项目详情（三源 + git 六操作 + 图谱入口 + 更新）
  ui/ScanSheet.kt         扫描单（路径三态 + 逐项目新增/已在册推导 + 覆盖披露）
  ui/Automation.kt        定时更新配置（settings.conf update.* 独立节读写）
  ui/SearchFilter.kt      侧栏搜索纯函数（过滤/两态空因/resultSummary）
  ui/ShortcutMap.kt       窗口级快捷键单点声明 + AWT 层统一接管 + 动作执行唯一出口 runShortcut
  ui/AiViews.kt           AI 设置页 + 对话页 + 设置四 tab（通用含语言选择器/关于含四文档）
  ui/L10n.kt              多语言单例（t(key)/语言状态/回退链 当前→en→key/settings.conf 读写）
  ui/L10nTables.kt        四语言表 + 四文档（GENERATED：gen_l10n.py 从 mac 基准生成，勿手改）
  ui/L10nCmpKeys.kt       CMP 特有键四语言（cmp. 前缀；以 zh 为源补 en/zh-TW/ja）
src/jvmTest/kotlin/
  engine/ContractTest.kt        fixtures 契约回归（真实引擎输出，缺必知键=契约过旧）
  ui/ConfidencePagesTest.kt     置信度/补丁体检判据（17 条：含覆盖面摘要、按类别筛）
  ui/TypeScaleTest.kt           字号档判据（2 条：最小字号 ≥ 12sp、display 档等宽数字）
  ui/MotionTest.kt              动效令牌与层反馈判据（19 条：macOS 两档时长曲线、预乘插值不经过半透明黑、按下色逐皮肤保 4.5、
                                页签区间、骨架静态、解析缓存、确认框只执行一次、页面舞台无过渡、水波纹两道守卫、
                                动画层上不许再叠静态底色）
  ui/InteractionUiTest.kt       交互反馈离屏像素判据（13 条：层反馈逐态量、退场播完才撤、中途反悔接着淡回、
                                预乘淡入逐帧不发暗、侧栏层悬停/按下色、动画值只在绘制期读、选中胶囊反馈、
                                下划线立即到位、骨架静态、进入过渡首帧）
  ui/AgentScrollTest.kt          agent transcript 自动滚动判据（不先跳末尾、半程在两端之间、200ms 后末项可见）
  ui/MarkdownTest.kt / ui/MarkdownRenderTest.kt  原生 Markdown 解析与结构渲染判据
  ui/DeepUpdatePromptTest.kt    深更新 prompt 覆盖缺失文件、AGENT.md 与 dry-run 草稿
  ai/AiOperationLogTest.kt      AI 日志顺序、上限、脱敏与外部 NDJSON 事件映射
  ui/AiActivitySheetTest.kt     AI 日志弹窗只读性与展开查看
  ui/GraphParseTest.kt          render 回执/路径提取/页头紧凑阈值/泳道标签对比度（按皮肤逐条量）判据（26 条）
  ui/IconAssetTest.kt           窗口图标判据：资源与 assets/icon/out 同一份字节、「森林谱系」几何配色、无第二份拷贝（3 条）
  ui/GraphHeaderLayoutTest.kt   图谱页头离屏布局判据（3 条：窄内容区标题单行、副标题让位、无回执时按钮仍在）
  ui/ScanSheetLogicTest.kt      扫描单判定判据（10 条）
  ui/CommitFormTest.kt          提交类型前缀判据（5 条）
  ui/SearchFilterTest.kt        侧栏搜索判据（11 条）
  ui/ShortcutMapTest.kt         快捷键声明判据（8 条）
  ui/AutoUpdateSettingsTest.kt  自动化配置判据（9 条）
  ui/HeroUpdateScopeTest.kt     hero 双轨范围判据（6 条）
  sysint/TrayQuickViewTest.kt   托盘摘要行判据（4 条）
  ui/L10nTest.kt          多语言判据（13 条：键集四语言对齐缺键即红/占位符一致/回退链/切换读写/四文档分发）
  ui/BoardContractTest.kt       看板列分配与披露判据（6 条）
  ui/DesignRefinementTest.kt    设计令牌判据（含「三级文字在每种底色上 ≥ 4.5:1」）
  engine/EngineMirrorDriftTest.kt  引擎 JSON 镜像双向漂移（fixtures/真机正向/真机反向）
  engine/EngineExecTest.kt       引擎子进程执行（stdout 纯净/超时/分流）
  engine/WriteOutcomeTest.kt     写操作回执（失败不得报成成功）
  ui/MarkdownTest.kt            原生 Markdown 解析与行内样式
  ui/DashScopeTest.kt / ui/CommitCountScopeTest.kt / ui/AiConfigTest.kt  纯函数判据
  ai/AiTest.kt                  mock 通道工具循环 / URL 门 / conf 合并 / 必填校验
  sysint/SysIntTest.kt          Exec 转义 / 自启写盘 / 深链解析
  resources/fixtures/           status/dashboard/milestones/docs/journal/confidence/render
                          真实引擎 JSON/文本（fixtures 全部真跑落盘）
```

判据纪律：判据只增不减；`scripts/build.sh --test` 跨套件求和，`failed=0` 才算过。
 skipped / 0 failed**
  （1 skipped = 只手动触发的皮肤对比度体检；体检需另行执行，且它读环境变量、不是任务输入——换环境变量必须
  `--rerun-tasks`，否则 UP-TO-DATE 直接跳过）。门禁脚本读的是 test-results XML，增量构建下会读到陈旧结果——
  当证据用的数字必须来自禁用缓存的那次。体检现有 `dashboard / board / milestones / confidence / patchcheck / settings /
  project / richtext` 八页；`richtext` 页是文档渲染样板（不依赖本机引擎）：14 套主题 44 段文字**冲突 0、偏弱 0**。
- **文档渲染多色化（2026-12-31）**：Markdown 与各类文件按角色取墨，颜色只在 `ui/RichInks.kt` 一处查，且只取
  换肤时保底过对比度的**文字级**令牌；语法墨逐皮肤派生（皮肤自己的七个语义色在 11 套皮肤里撞色：撞色的角色转色相，
  落定后按 4.5:1 保底——`RichInkTest` 逐皮肤钉）。零依赖词法器 `ui/Syntax.kt` 覆盖 29 种语言 / 格式（无损契约：
  tokens 接回去逐字等于原文）。Markdown：四级标题四色、行内代码底片、引用竖线、自排表格、嵌套列表四色圆点、
  自绘任务框、围栏代码按语言着色；整份文件按格式分派（`DocumentText`）：`.md` 彩色 Markdown、`.csv/.tsv` 表格
  （300 行上限如实说明）、其余按扩展名 / 文件名着色（`Dockerfile` `Makefile` `.env` 等按整名），认不出的语言原样等宽。
- **留白纪律（2026-12-31）**：用户第三次实拍指出文字贴边（红框圈着 PORTAL 卡链接行与卡片底边）。上一轮把「三个
  单位」读成 12dp，且行高按标称行高算——12sp 的字在这套字体里实排 17dp 高，写 12 的留白落到真实只剩 10–11。
  现行：**外框 24dp**（卡片 / 面板 / 画板 / 舞台的边框到文字）、**内框 12dp**（卡内带描边或底色的行 / 格子 / 信息盒），
  控件不计、无描边的文字链接照外框量。判据不再逐处钉：容器挂语义类别 `D4Edge`（`FRAME / INNER / CONTROL`），
  `textKeepsItsDistanceFromEdges` 在真实组件树上**逐个文字**找最近的边框容器量四边距离，并抓「不在滚动视口里却被裁」，
  没挂类别即违规；覆盖主画板（有 / 无 AI 记录）、放大态与全部子面板（文档 / Git / 提交表单 / Git Tree / 操作详情 /
  项目说明 / Agent 权限盒），常驻对照证明它红得了。行高全部从文字实排高度重推（操作行 60、文档行 44、执行卡 78…），
  画板 **992×820**（256 / 376 / 280，正好 7 行操作）、标准面板 340×820。判据先红（94 处）后绿（0）。
  **同日铺到全部页面**（`ShellSpacingTest`）：顶栏 / 侧栏 / 内容条按「条」12，页面容器、卡片、弹层 24，固定高度的卡随内容
  重排（KPI 124 / 仓库卡 192 / 里程碑卡 136 / 顶栏 42），中英文各量一遍。
  详见 [PLAN.md](PLAN.md)「留白纪律」「留白纪律·外壳」。
- **v0.5 画布重构（2026-12-19）**：仓库任务画布改为三列白板（初版 920×620：232 / 352 / 256，现 992×820：256 / 376 / 280）；
  中列整列为「操作记录」主面板（更新 / 文档 / Git / AI 聚合 + 筛选计数 + 底部 **GIT · 最新提交**
  小栏目 + 底栏），右列无 AI 时执行轨道收成 84 高、STACK/PULSE 各 196，有 AI 时为 206 + 两卡轨道
  与 135/135；点击内容一律不弹窗，在画板右侧 316×620 就地展开关联子组件并用 SVG 等价 Canvas 连线
  （右列直连弧线；左/中列经 262/630 走廊上行绕板顶）；受管文档改为 README/AGENTS/CLAUDE 三份同栈
  同步视图（sticky 标签跳转 + 缺失占位）、Git Tree 读引擎 `git log --json`、Git 操作内联提交表单、
  Agent 执行记录改为操作记录派生的紧凑卡（权限在展开的 Agent 子组件内签署）、项目说明子组件；
  文字统一 ≥12sp 并加强所有卡片/子组件内边距与页脚行高；14 主题对比度体检 0 冲突。
  同一仓库支持同时并排打开多个子组件（`openChildren` 按 `panelKey` 去重、场景宽随面板数增长、
  每面板独立连线/关闭按钮与焦点、Esc 收焦点/最近面板）；平移/缩放/视口状态改为 State 对象只在
  `graphicsLayer`/指针回调/页头缩放小域读取，拖拽与滚轮不再重漫画布子树；PULSE 四格 `fillMaxWidth()`
  等宽铺满半列（修掉格宽随文字长短一宽一窄的错位）；复查同类问题修复 Git/GitTree 摘要行长标签
  挤占（分支省略、计数/排序/ref 完整可见）与执行轨道英文省略号、文档状态标签映射（空文件/不可读）；
  画板内子面板全部支持右缘/底缘/角点拖拽调尺寸（280×380–1200×1600，跨度按 panelKey 记忆），
  受管文档面板默认 584×920「最大适配」，README 表格整幅可见。主画板同样可拖右缘/底缘/角点调尺寸
  （**等比** 0.6–2.0：画板内是固定构图，宽高锁定不拉伸；与子面板同一把缩放锁，1:1 跟手）。
  **交互模型 v0.6（2026-12-30）**：「适配」有可读下限 85%（不再把画布缩成 60% 的蚂蚁，放不下靠平移）；
  一窗一份文档（多份文档 = 多扇窗）；点主画板元素 = 定位跳转到对应窗（不重复开窗）；面板与主画板头部有
  放大 / 还原标记——面板放大铺满舞台按 100% 重排，主画板放大铺满舞台（≤1.5 倍）。
  详见 [PLAN.md](PLAN.md)「v0.5 画布交互模型 v0.6」与 `docs/ui-cmp/2026-12-19-canvas-v5/`。
- **v0.4 跨平台客户端重构（2026-12-18）**：新桌面外壳（顶栏菜单/引擎状态/齿轮偏好 + 工作台侧栏：搜索 /
  综合预览 / 里程碑 / 仓库列表 / 状态条）；综合预览承接 KPI 数字滚动与里程碑进度环、时间窗活跃、语言/提交构成、
  需要处理、Agent 线程、里程碑与虚拟化仓库预览卡，「添加 / 扫描仓库」在页头；仓库详情改为内容区任务画布
  （更新轨道 / 图谱入口 / 项目说明 / 更新回执 / Agent 线程 / 文档堆 / 仓库脉搏 / 最近日志，支持平移缩放）；
  里程碑双栏与表单复用；偏好改为窗口内模态（Agent 与执行 / 外观 / 通用 / 开源感谢），设置不再占主导航。
  Agent 列表只剩一份：首项内置 `Canopy Agent`（默认），其后本机 ACP 探测结果；旧 `ai.agentBackend` /
  `ai.systemAgentId` / `ai.systemAgentAllowSwrites` 迁移到 `agent.default`；Koog 只出现在开源感谢的许可证归属。
  ACP 探测以官方注册表 v1.0.0 快照（资源 `acp-registry.json`，46 个 Agent，binary/npx/uvx 分发）为准：
  解析 PATH / npm 全局 / `~/.npm/_npx` 缓存里的真实启动入口（不联网自动安装），并行握手
  initialize → session/new；本机实测已检测到 7 个（4 个就绪：Claude Agent / Command Code / MiniMax Code /
  Qoder CLI；Codex 需登录；Cline 缺平台二进制、pi ACP 缺 pi 可执行，均显示引擎/进程原因）。偏好内提供 46 条
  ACP 注册表目录（搜索、检测状态、安装方式；不自动安装）。
  ACP stdio 后端实现 initialize → session/new → session/prompt、session/update 流式事件与
  session/request_permission 权限（只读默认 / 每次询问在画布确认 / 允许写操作）。14 套主题走令牌 + 皮肤签名
  （Y2K/Aero 铬面饰条、粗野硬投影、玻璃光泽、画布底纹等）；减少动效覆盖应用开关与系统偏好（`SystemMotion`）。
  旧 UI 文件与源文本守卫保留、新根在 `Main.kt` 就绪分支接入；详见 PLAN.md「v0.4 跨平台客户端重构」。
- **v0.4 完成度审计补缺（2026-12-18）**：补齐批量浅/深更新入口（操作菜单，走既有确认与结果面板）、
  定时更新设置（偏好通用页复用 `SchedulePane`）、Git 五操作（画布页头菜单：pull/push/fetch/stash/unstash +
  提交单）、文档正文阅读（文档堆点开原生 Markdown sheet）、分支/合并建议（仓库脉搏物件）、项目群 AI 说明；
  AWT 快捷键桥接新外壳（Ctrl+1/2/3/4/7/8 导航、Ctrl+, 偏好、Ctrl+F 聚焦侧栏搜索），画布改为拖动/无修饰
  滚轮平移 + Ctrl/⌘ 滚轮光标锚点缩放（纯函数几何 + 绘制期动画）；移除死代码与重复 ACP 探测函数；活点脉冲 /
  卡片悬停 / 彩纸都改为绘制期读动画值且减少动效完全静止。图谱 `GraphPages / GraphEmbed / HtmlWebView`
  相对基线零改动、沿用原整页 GraphPage 接线与 confidence/patchcheck 初始模式。禁用缓存全量
  **485 项，484 passed / 1 skipped / 0 failed**；详见 PLAN.md「v0.4 完成度审计与补缺」。
- **v0.4 收尾（2026-12-18）**：综合预览的「添加 / 扫描仓库」改为 v0.4 定制 `DesktopScanSheet`
  （复用既有路径三态/逐项推导/聚合披露纯函数与 CMP 自绘目录选择器，扫描进行时标题下绘制期扫描光束，
  减少动效退化为静态条）；ACP 注册表目录每项新增「复制安装命令」按钮（只复制不自动安装包）。
- **图谱嵌入回归修复（2026-12-18）**：Compose 1.13 升级把 `compose-webview-multiplatform` 升到 2.0.3 后，
  图谱页 WebView 的 `onSizeChanged` 不再触发（整页空白，旧/新外壳一致）；固定回 1.9.40 后同环境
  `webview-laid-out → graph-webview-loaded → WEBVIEW_SCALE` 正常，图谱页继续按旧 CMP 路径渲染。
  禁用缓存全量 **485 项，484 passed / 1 skipped / 0 failed**。
- **v0.4 内部逐页对齐设计稿（2026-12-18 第二轮）**：按用户「标题栏无所谓、内部必须一样」要求把外壳与
  三个页面内部逐项对齐设计稿（上一轮 36/46/188 等旧尺寸已被取代）：顶栏 38dp、内容条 48dp（面包屑 +
  跳转/操作胶囊 + 默认 Agent 胶囊 + 刷新）、侧栏 232dp（<1080dp 收窄 176dp，首尾字母头像 / 状态点 /
  底部状态条）、偏好栏 180dp + 模态 866×610（开启时底层外壳 `blur(8dp)`）、综合预览右栏 292dp /
  KPI 86dp / 仓库卡 174dp、里程碑卡 100dp + 详情 292dp、画布世界 900×620 新物件布局。综合预览重排为
  页头 / 四 KPI（里程碑进度环右置）/ 两列仓库卡（4 枚自适应任务 chip + 5 格任务条 + 页脚）/ 右栏三卡 /
  底部语言分布与近 7 天活跃柱；里程碑改为分段桶 + 仓库下拉 + 左卡右详情；画布重写为
  RAIL/PORTAL/NOTE/STAMP + 双 Agent 线程（内联权限卡）+ STACK/PULSE/LEDGER；偏好重做为 4 列 14 张材质
  缩略卡（`ThemePreview` 逐主题重画）、2 列 10 张开源许可卡、内置 Agent 展开卡 + 模型渠道子页；
  `Panel/Inset/RowSurface` 与 `Radius.panel/overlay/controlLg` 令牌化，14 套 `D4SkinFlavor` 去重；
  随后按用户「加强圆角」要求再提一档：Fluent 面板 14dp / 模态 20dp / 胶囊控件 12dp / 新增 `Radius.tile` 8dp，
  直角皮肤保持 0，并重拍全部实拍证据。
  修掉 translucent 主题画布嵌套叠白导致的对比度冲突、窄窗白板被父约束截断（`requiredSize`）、12sp 行高
  裁切。页面数据均以引擎披露为准（不伪造里程碑完成项/图谱快照/线程进度）；14 主题最终体检 3388 段文字
  **0 冲突**（93 段 3.0–4.5 小字边界）；真窗口实拍与 14 主题样张更新到 `docs/ui-cmp/2026-12-18-canopy-v4/`。
  禁用缓存全量 **485 项，484 passed / 1 skipped / 0 failed**（`DesktopV4Test` 21 条 + 权限卡内联 UI 交互 1 条）；
  详见 PLAN.md「v0.4 内部逐页对齐设计稿」。
- 与设计稿的有意偏差（后续者不要当 bug 修）：
  - 窗口装饰沿用 OS 原生标题栏；顶部菜单栏仍是原生应用菜单（用户明确标题栏无所谓）。
  - 缺字段遵守「不回落 0 / 不伪造」：里程碑无完成项比例 → 显示截止/创建以来提交/tag 状态，不写假 `0 / 3`；
    图谱入口无单仓库快照时间与置信度 → 写「热力图与结构图独立全页」，不编造 68 分；线程无进度字段 →
    不确定进度条，不写假 52%；无 Agent 线程时显示设计空态（权限卡由 pending 真实驱动并有 UI 判据）。
  - 图谱入口保留代码图谱 / 架构图两个独立页链接（设计稿只画一个「打开全页」，两图谱都必须可达）。
  - 内置 Canopy Agent 的模型渠道/API Key 配置收进次级子页「模型渠道与密钥」（复用 AiSettingsPane 与安全
    存储）；写入权限瓦片写回 `ai.systemAgentAllowWrites`。
  - 仓库卡宽 <360dp（窄窗）任务 chip 自动换短文案避免省略号，≥360dp 使用设计完整文案。
  - 偏好是窗口内模态而非独立原生 Settings 窗口；ACP 注册表只探测与复制安装命令，不自动安装。
  - 12sp 最小字号守卫使小字比设计稿 10–11px 略大；93 段 3.0–4.5 偏弱项均为三级小字边界，0 冲突。
- 判据：禁用缓存全量 **485 项，484 passed / 1 skipped / 0 failed**（1 skipped = 只手动触发的
  `SkinContrastAudit`）；`DesktopV4Test` 21 条含尺寸钉死与 14 主题签名覆盖。
- 历史发行包（上一阶段）：`canopy_0.1.0_amd64-with-engine.deb`（109 MB，SHA-256
  `c54b79efeb7e730b42dfc194665d01aa728f8f5a9ca9829f2ce99d58faebb31d`）已在临时 HOME 完成安装与冒烟；
  本分支尚未重打安装包。
- 历史发行包（`next/cmp` 阶段）：`canopy_0.1.0_amd64-with-engine.deb`（109 MB，SHA-256
  `c54b79efeb7e730b42dfc194665d01aa728f8f5a9ca9829f2ce99d58faebb31d`）曾在临时 HOME 完成安装、
  jar/引擎/sidecar 一致性与打包态冒烟（`STARTUP_MS=1014`）：空仓库深更新成功创建四份规范文档，
  项目详情中的 README 以 Markdown 结构渲染。用户真实安装目录未热替换——当前有正在运行的 Canopy，
  最新包待该实例退出后同路径覆盖安装。
- 内置 agent（历史实现）：Koog 1.4.0 in-process + Cambium MCP 工具桥；v0.4 起设置页只暴露 ACP 单列表，
  旧三后端只作为未迁移安装的兼容路径保留。
- 本机安装的是用户级完整包 `~/.local/opt/canopy`（Canopy + Cambium 0.3.0 + OpenCodeReview 委托 sidecar），
  命令 `~/.local/bin/canopy`，菜单项 `~/.local/share/applications/canopy.desktop`；系统级 `/opt/canopy` 未安装。
  引擎源码分支为 `feat/embed-ocr-delegate`。旧的 `~/.local/libexec/cambium` 是开发期安装，打包态客户端不会优先用它。
- **品牌升级（2026-11-26）**：整个项目 **Sylva**；客户端 **Canopy**（包名 `canopy`、发行 deb `canopy_0.1.0_amd64-with-engine.deb`、
  安装路径 `/opt/canopy`）；引擎 **Cambium**；置信度 **Dendro**（引擎内的独立包）。客户端这边：
  Kotlin 包 `canopy.*`、窗口标题 / 侧栏 / 托盘 / 菜单 / 通知身份、图标资产名 `canopy.*` 全部跟上；
  引擎调用改教新写法（`cambium dendro gen|check|patch|merge`，旧写法引擎仍认）；引擎发现
  `CAMBIUM_BIN`（旧名 `MOONGIT_BIN` / `DEEPGIT_BIN` 兜底）→（打包态）自带完整引擎包 → 仓内构建
  → PATH（`cambium` / `moongit` / `deepgit`）→（开发态）本机安装的完整引擎包 → `~/.local/bin/cambium`；
  不完整的捆绑包（缺 OCR sidecar）跳过；
  嵌入声明改注入 `window.CAMBIUM_EMBED`（产物两个名字都读）。
  **已装机器的自动迁移**（`sysint/LegacyPaths.kt`，判据见 `LegacyPathsTest`）：`~/.config/deepDolphin →
  ~/.config/canopy`、`~/.cache/deepDolphin → ~/.cache/canopy`（WebView 原生包 400MB 在里面，不搬就得重下）——
  整目录改名、搬不动就继续用旧的；钥匙串的 key 先按新属性找、找不到按旧属性兜底；自启条目
  `deepdolphin.desktop` 在启动时换成指向当前客户端的 `canopy.desktop`（开发态入口不可用时不动）。
  ⚠️ 旧包 `deepdolphin` 不会自动卸载：装新包后请 `sudo apt remove deepdolphin`（或等价的包管理器操作）。
  （本机从没装过 deb——`dpkg` 里没有 `canopy` 也没有 `deepdolphin`；本机的客户端是免 root 的用户级安装，
  见「构建与运行 · 免 root 安装」。）
- **交互与动效批（2026-12-05）**：Fluent 层反馈（静置 / 悬停 / 按下，动画值只在绘制期读）、页面 / 弹层 /
  折叠区的进出场过渡、确认框升级为窗口级模态（整窗遮罩 + Esc + 红键持焦）、水波纹全局关、骨架画刷与
  时间解析两笔性能。按下色出处、时长曲线、预乘插值等收口在 `ui/Interactions.kt`；逐皮肤按下色保 4.5
  由 `MotionTest` 钉，像素级由 `InteractionUiTest` 量。真窗口逐帧数据与「Crossfade 不同版面互 fade 会叠印
  且冻结」的回归经过见 PLAN.md 本批一节。
- **UI/UX 与性能批（2026-12-17）**：安装并应用 `emilkowalski/skills` 的 design-engineering、动画审查、
  动画性能、worst-case、layout-shift 与 interruptibility 规约。近万模型目录改为过滤 + lazy 下拉；仪表盘 /
  看板 / 里程碑 / 详情 / agent 历史拆成稳定 key 的可见行；图谱 probe/render 串行，WebView 按加载代际
  丢弃旧完成事件；设置 IO 移出 composition；里程碑新建改响应式 sheet；工作条成为唯一更新入口；
  新增「减少动态效果」（`app.reducedMotion`）。真窗口截图与验证边界见 PLAN.md。
- **动作去重批（2026-12-17）**：全局刷新只保留菜单条右侧常驻按钮，浅/深更新只保留 WorkBar；
  操作菜单仅保留停止更新。仪表盘、看板、详情不再重复摆放刷新/更新；图谱页刷新只管重载已有产物。
  新增源码归属判据与真红负控，禁缓存全量 **414 项，413 passed / 1 skipped / 0 failed**。
- **macOS 动效对齐批（2026-12-17）**：按 SwiftUI `DSMotion` 收敛为 quick 120ms easeOut / standard 200ms easeInOut；
  页面、列表、Tab、disclosure、骨架不再做自定义动画，卡片不再上浮；sheet 只淡入淡出，agent transcript
  新增 200ms 自动滚动。仓库删除收进行尾三个点与右键共享菜单，必须再走确认框。禁缓存全量
  **418 项，417 passed / 1 skipped / 0 failed**。
- **深更新补齐与 AI 活动日志批（2026-12-17）**：深更新会直接创建缺失的 `README.md` / `AGENTS.md` /
  `AGENT.md` / `CLAUDE.md`，agent prompt 从引擎计划派生并保留 dry-run 草稿；定时深更新也走同一 AI 编排。
  原生 Markdown 增加嵌套/任务列表、Setext 标题、真表格、代码语言与横向滚动、图片链接、删除线等。
  「操作 → AI 操作日志」可查看深更新、图谱、说明与连通性测试的会话级事件；只读、脱敏、重启清空。
  客户端禁缓存全量 **436 项，435 passed / 1 skipped / 0 failed**。
- 图谱两页的**嵌入尺寸融合**（2026-11-26）：产物按拿到的视口排布（引擎侧：架构图泳道折行、热力图按区域选列），
  外壳这边把回执挪进页头、底部不再压条、把控件高 / 圆角令牌递给产物、窗口最小 960×640。详见 PLAN.md。
  客户端退回没有尺寸令牌的写法也不坏——产物那边每个变量都有回退值。
- 界面外观：设置 · 通用 ·「外观」内置 **14 套皮肤**（namethatui.com/styles 全风格，flat design 除外）——
  玻璃拟态 / 液态玻璃 / 新拟态 / 黏土拟态 / 新粗野主义 / Y2K / Frutiger Aero / 拟物皮革 / 远古网页 /
  Aqua / Windows Aero / 极简主义等，即点即换、settings.conf 持久化（`app.skin`）。
  文字与表面的对比度在换肤时保底（`ui/Skin.kt`：文字级语义色、四层表面模型、光泽预算；静置面三级文字
  7 / 6 / 5）；主文字的极性看主题色——浅色主题纯黑、深色主题纯白，容器上的前景只有纯黑 / 纯白两种，`SkinTest` 逐套守卫；另有只手动触发的离屏体检——`CANOPY_SKIN_AUDIT=<目录> gradle jvmTest
  --rerun-tasks --tests '*SkinContrastAudit*'`（需要显示器；再加 `CANOPY_SKIN_AUDIT_HOVER=1`、
  `CANOPY_SKIN_AUDIT_PRESSED=1` 会把每个可点节点的悬停 / 按下态也量一遍）——按语义树量每段文字的实际像素
  对比度：14 套 0 冲突；悬停 / 按下遍仅 aero 项目页悬停态红 / 绿字 2 处（基线同值，玻璃悬停底的存量边界）。
  **仓库与本地目录不改名**（2026-11-27 定）：两个仓库都开着 GitHub Pages，改名后 Pages 地址不跳转；
  `~/.deepgit` 也不动（用户定）。
  **基线**（2026-11-27）：`next/cmp` 包含本仓全部开发分支（`main`、`dev`、`next/bui`、`docs/agents-md-bootstrap`、
  `feat/deepin-engine-capabilities`）；`gh-pages` 是 Pages 的部署产物，不算开发分支。根目录的 `AGENTS.md`
  是这个仓库的协作指南（仓库形状、构建、约定、测试纪律）。
- 图谱两页依赖引擎产物的嵌入模式（0.3.0 开发构建）：引擎退回 0.2.x 时图谱照常出图，但是原样内嵌的样子。
- **真窗口实拍（2026-11-25，DISPLAY=:0，打包后的 deb 提取运行）**：截图与逐张说明见
  [`docs/ui-cmp/README.md`](../docs/ui-cmp/README.md)。此前入库的 48 张旧图已退役——其中
  至少 9 张截到的是 IDE 而不是本应用，还有「图谱页验证通过」的图其实是空白页。
- 图谱两页**首次真正显示**（2026-11-25 之前在本机从未渲染出内容，三层根因见 PLAN.md）。
- 引擎发现顺序与各端一致（EngineLocator.kt）：`CAMBIUM_BIN` → `MOONGIT_BIN` / `DEEPGIT_BIN`（旧名兜底）
  → **打包态**应用自带的完整引擎包（`$APPDIR/engine/bin/cambium-engine`，先于 PATH，避免被本机旧引擎顶掉）
  → 仓内构建 `../cambium/target/release/bin/main`（目录名 `cambium`/`moongit`/`moonGit` 都试）→
  PATH（`cambium`/`moongit`/`deepgit`）→ **开发态**用户级/系统级安装的完整包 → `~/.local/bin/cambium`。
  捆绑包必须完整（启动器 + `cambium.bin` + OCR sidecar），半残包直接跳过。

## 构建与运行

```sh
cd client
scripts/build.sh            # 编译（gradle build）
scripts/build.sh --test     # 编译 + 全量判据（jvmTest），末行 CMPTEST_SUMMARY，failed≠0 即失败
scripts/build.sh --run      # 编译后真窗口启动（需 DISPLAY）
scripts/run.sh              # 同上（gradle run）

scripts/package-device.sh   # 打发行 deb：客户端 + 捆绑引擎 + OCR 委托 sidecar（唯一的发行物）
scripts/install-user.sh     # 免 root 装到用户目录（只接受 *-with-engine.deb）；--uninstall 卸掉
```

依赖：JDK 21 + 仓库 Gradle Wrapper（9.8.1）；本机 JDK 由脚本自动定位，Gradle 首次运行自动下载 distributions。
KCEF/JCEF 在 JDK17+ 完成反射初始化所需的两条 `--add-opens` 已进 jpackage `--java-options`
与本地 `run` 任务（build.gradle.kts）。**门禁证据必须禁用缓存**（见上）。

**免 root 安装**（`scripts/install-user.sh`，不需要 sudo）：系统级安装是 deb（`/opt/canopy`）；没有 root
或不想动系统的机器，用这个把打好的 **with-engine** deb 装进用户目录——应用镜像 `~/.local/opt/canopy`、
启动器 `~/.local/bin/canopy`、应用菜单项 `~/.local/share/applications/canopy.desktop`（只对当前用户）。
安装前校验客户端、引擎启动器、真实二进制、OCR sidecar 四件齐全，缺一拒绝（裸 deb 不再接受）。
配置、缓存、引擎发现与系统级安装完全一样；以后系统级装了完整 deb（三件套齐全且引擎自检通过），
启动器自动改走 `/opt/canopy`；`--uninstall` 只卸这三样，不碰配置和缓存。

`CAMBIUM_BIN` / `DEEPGIT_BIN` 指向别的引擎构建时注意：`~/.cache/canopy/kcef/` 下的原生包
按引擎无关的固定版本安装（见 ui/JcefBundle.kt），与引擎版本无关。

## 功能面（侧栏导航 + 搜索框 + 仓库行；路由七页 + 跟仓库走的图谱两页）

| 页 | 内容 |
|---|---|
| **仪表盘** | 汇总概览 +「添加/扫描」开扫描单（路径三态判定 + 逐项目新增/已在册推导 + 三种「没扫完」分开说）；KPI 磁贴 / 语言分布 / 里程碑 / 活跃项目 + 筛选；Fluent 分层底 + hover reveal。全局刷新在菜单条右侧，更新在工作条 |
| **看板** | 按引擎 `branch.status` 原值分列（active/stale/idle/merged），不重算引擎已给的结论；采集失败单独「读不出」列；分支返回不全在页头披露「引擎返回 M/N」；列头计数与行数同源 |
| **里程碑** | 列表 + 新建（tag 自动达成/date/desc）+ 行内动作达成/重开/放弃/删除；删除/放弃必过确认框 |
| **项目详情** | 单项目三源（`status <名>` / docs / journal，失败不短路、逐源披露）+ git 白名单六操作（commit 带类型前缀选择 + ok/output 结果反馈，失败信息留住）；浅/深更新由 WorkBar 持有；入口按钮「代码图谱/架构图」打开仓库对应页面，页内显式 AI 生成 |
| **设置** | 四 tab：**通用（语言选择器 + 减少动态效果 + 自启动）**/ AI（models.dev 可搜索渠道与模型目录、API 兼容格式、每渠道 key、系统 agent）/ **自动化**（定时更新：间隔档 0/1/3/6/12/24 小时 + 浅/深轨道，写 settings.conf `update.*` 独立节、改完立即生效）/ **关于（四文档子 tab：关于/帮助/开源感谢/更新日志，四语言内容对位 mac DocsPages）** |

**代码图谱（热力图）/ 架构图**是跟着仓库走的独立页面（`Route.GRAPH` / `Route.ARCH`，
入口在各仓库详情页，不弹窗——用户定稿 2026-11-25；mac 是独立最大化窗口，此处不追 mac）：
两个图都由 Koog/系统 agent 按引擎 `skill graph` 的不同 playbook 调用工具生成，客户端不硬编码生成管线。
代码图谱默认基础 index-only 模式；可选「置信度评估」模式把置信度 + OCR + 补丁作为一个能力包执行。
架构图是独立功能，没有置信度开关。引擎产物经 JCEF WebView 直载（全应用仅有的两处 WebView）；
侧栏高亮所属仓库，页头「返回仓库」，底部回执条给版本/复用判定；产物路径进程内缓存，
再次进页先秒出旧图再后台核验（复用就不重载）。进页只读探测已有产物，没有产物时等用户显式点「AI 生成」。

- C2 周期轮询 5 分钟 + 手动刷新（AppModel.startPolling；refreshAll 逐源失败不短路）。
- 定时更新（自动化 tab）：AppModel 协程定时器，首轮延迟 10 分钟防启动即全量更新；与 mac
  差异如实：无守护进程，随应用存活、退出即停；系统通知/AI 简报未接。
- 仓库列表每行提供“三个点”操作菜单，也支持右键打开同一菜单；无效/不可读仓库也可移除。
  删除项不在行尾直接露出，点击后仍走窗口级确认，只删除引擎注册项，不删除磁盘仓库文件。
  删除当前正在查看的仓库时先回仪表盘，再刷新列表。
- 侧栏搜索：项目名 + 分支名大小写不敏感子串过滤，空结果两态分开说（本来就没有 ≠ 没匹配上），
  匹配时给「匹配 N / M 个仓库」行；Ctrl+F 聚焦搜索框。
- 窗口级快捷键（ShortcutMap 单点声明，与 mac 全表一一对应、⌘→Ctrl）：视图 Ctrl+1/2/3/7/8、
  当前仓库 Ctrl+4、设置 Ctrl+,、刷新 Ctrl+R、浅更新 Ctrl+Shift+U、深更新 Ctrl+Shift+Alt+D、
  停止更新 Ctrl+.、查找 Ctrl+F。**在 AWT 层统一接管**（ShortcutMap.AppShortcuts）：焦点在主画布、
  输入框、弹出的菜单还是图谱页的 WebView 里都一致生效——原先挂在 Compose 焦点链上，
  刚启动什么都没点、或被点的控件随即消失时快捷键全哑。
- 写操作纪律：每次写都留一行结果（✓/✗ 带原因），引擎调用全在协程 IO。
- 深链启动参数（C10 已接线）：`--section dashboard|board|milestones|confidence|patchcheck|project|graph|arch|settings`、
  `--project <名称>`（section 与 project 一次落地）；非法 section 宽容落 dashboard，不崩。
- **多语言（L10n）**：四语言 zh-CN / en / zh-TW / ja，键值表从 mac `L10n.swift` 脚本搬运
  （`client/scripts/gen_l10n.py`，504 键照搬不改写）+ CMP 特有键以 zh 为源补齐四语言
  （`ui/L10nCmpKeys.kt`，`cmp.` 前缀）；全部视图文案走 `L10n.t(key)`（语言是 Compose 状态，
  设置-通用切语言即时全界面生效）；语言存 settings.conf `app.language` 独立节，未配置时跟随
  系统语言、认不出缺省 zh-CN。已知边界如实：AI 层错误/提示词不本地化（mac AIClient 同口径，
  中文为诊断语言）；托盘 AWT 菜单标签在启动时定格（换语言重启后生效）。

## AI 层（客户端 AI，引擎 AI 无关）

- **models.dev 目录驱动**：随包 v2 chat 快照（328 provider / 9,813 model，投影后 2.8 MB）+
  `~/.cache/canopy/models-dev.json` 异步刷新；渠道、模型、端点与工具调用/推理/上下文/费用元数据都来自目录。解析器兼容 v1 与 v2；v2 的模型级 `api.<protocol>.base_url`
  直接决定兼容格式与端点，只有旧 v1 快照才按 npm/端点线索建议。设置页支持目录下拉与手填 model id，
  页面最底部保留自定义端点、模型与兼容格式；目录刷新失败继续使用快照并显示原因。
- **五种显式 API 格式**（`ai/Engines.kt`）：OpenAI Chat Completions、OpenAI Responses、
  Anthropic Messages、Gemini generateContent、Ollama 原生 `/api/chat`。格式由 metadata 声明/线索建议并
  显式持久化，不把 provider endpoint allowlist 写死在客户端；`/v1`、`/v1beta` 等版本段不会重复拼接。
  URL 只放行 `https://` 与精确回环 `http://127.0.0.1`/`http://localhost`/`http://[::1]`，错误体脱敏。
- **key 纪律**：key 按 provider 存 libsecret（`secret-tool` 子进程），自定义端点再按规范化 URL 哈希隔离；
  0600 文件兜底会在设置页明确标注。旧全局 key 只在启动时迁移到当时配置的 provider/endpoint，之后各渠道
  不再回退共享，避免把旧 key 发去错误端点。旧配置的空 `ai.baseURL` 也在启动时从目录迁移。
  `settings.conf` 只存 `ai.providerID/model/baseURL/apiFormat/customEndpoint`，保存只合并 `ai.*` 键；
  key 不回填明文。
- **agent 执行**：Koog 1.4.0 in-process + Cambium MCP 工具桥是内置后端；系统 agent 可探测并替换它。
  五种 API 格式都经统一 `AIEngine`（URL 策略、禁重定向、错误脱敏、Gemini functionCall/functionResponse），
  引擎 `agent capabilities` / MCP 注册表是工具能力唯一来源，客户端不写第二套 dispatch。
- **Markdown 渲染**：原生渲染（`ui/Markdown.kt`）：ATX/Setext 标题、段落、嵌套/任务列表、有序列表、
  引用、围栏代码（语言标签 + 横向滚动）、分隔线、真表格、粗体/斜体/删除线/等宽/链接/图片链接。
  AI 回答、帮助与关于文档、托管文档正文都走它——**WebView 只用于代码图谱与架构图两页**（用户定稿）。
- **AI 位置**：深更新文档同步、代码图谱可选置信度评估、独立架构图、里程碑；没有独立「AI 助手」入口。
  「操作 → AI 操作日志」是只读活动记录，不是助手入口；更新后的 AI 简报通知仍未接。

## 系统集成（C10，Linux 通用 freedesktop 机制，无 DDE 专属）

- 深链 `--section`/`--project` 已接线（Main.kt → SysInt.parseDeepLink）。
- XDG autostart 写盘（Exec 绝对路径整参数转义）在 sysint/SysInt.kt，界面开关已接线
  （设置「通用」tab，仅打包安装态可开）；notify-send 封装（缺席如实降级）有判据覆盖，
  界面开关未接线。
- SystemTray 常驻速览：已实现（X11 简版——AWT SystemTray 圆点图标 + 摘要行/打开面板/退出，
  摘要随 status 流推送，`dirty=null` 是读不出 ≠ 0；isSupported false 静默降级。
  mac MenuBarExtra 的弹窗项目行/迷你进度条不做，头注释标注形态差异）。

## 分发

- jpackage：deb / AppImage（build.gradle.kts nativeDistributions；Linux 菜单项 + 快捷方式）。
- JCEF 原生包**不随包分发**（约 217 MB）：首次打开代码图谱/架构图时下载到
  `~/.cache/canopy/kcef/jbr-21.0.4+8-631.2/`，只此一次；界面按阶段如实显示（定位/下载 xx%/
  解压/安装/启动），连续 30s（解压安装阶段 180s）无进度才判停滞，后台装完自动切上。
  不可用时页面如实给原因 + 引擎产物路径（可手动打开）。
- **原生包钉死版本、从 JetBrains CDN 下载**（ui/JcefBundle.kt）：KCEF 的默认下载追
  JetBrainsRuntime 的「最新」release，而 Maven 上的 Java 绑定是定版的——实测 2026-11-23
  下到 Chromium 150 的 JBR 25，原生按名字找 `CefRequestContextSettings`，旧绑定里没有，
  加载真实 URL 必崩（ClassNotFoundException → SIGSEGV）。钉的是与绑定同源的
  `jbr_jcef-21.0.4-linux-x64-b631.2`（222 个公共 org.cef 类逐类比过成员签名，native 全同）；
  GitHub 上旧 release 的二进制已被清掉，所以走长期保留的 cache-redirector CDN。
  目前只钉了 linux-x64；其它平台退回 KCEF 默认下载（未验证）。
- 已知代价：这台机器走 IPv4 到 CloudFront 只有约 200 KB/s（IPv6 通时 12 MB/s），首跑下载
  十几分钟；原生包随 deb 内置可免掉这次下载，但包体 +217 MB——取舍待定。

## 代码结构（按磁盘）

```
src/jvmMain/kotlin/canopy/
  Main.kt                 入口：窗口 + 引擎探活 + 侧栏外壳（七路由 + 图谱两路由 + 搜索框）+ 深链接线
                          + 退出兜底（关闭钩子 4s 不退就 halt——CEF 钩子在浏览器异常时会一直等）
  engine/Engine.kt        引擎命令封装：读（status/dashboard/milestone list/docs/journal/tools/
                          graph confidence/patchconf）写（milestone、git 六操作、update/deep/
                          全部、scan/add/remove、render index/arch、patchconf merge）
  engine/EngineLocator.kt 引擎发现 + 探活（version）+ 子进程执行（超时强杀；runMerged/runSplit）
  engine/Models.kt        --json 契约模型（kotlinx.serialization；缺键=契约过旧的口径）
  engine/EngineStub.kt    判据用引擎桩（必填校验在引擎调用之前）
  ai/AiModels.kt          协议形状 + ApiFormat + ai.* conf 合并纪律
  ai/ModelCatalog.kt      models.dev 快照/缓存解析与刷新（零 UI 依赖）
  ai/Engines.kt           五种 API 格式 + 工厂（URL 白名单、版本段拼接、失败原因）
  ai/KoogAgentBackend.kt  Koog single-run agent + 引擎 MCP 工具桥
  ai/AgentCore.kt         UI 历史/取消到 AgentBackend 的适配层
  ai/AiOperationLog.kt    有界会话 AI 事件存储、typed sink 与 key/token/URL 脱敏
  sysint/SysInt.kt        notify-send 封装 + XDG autostart + 深链解析（纯函数可测）
  sysint/TrayQuickView.kt SystemTray 托盘速览（X11 简版；isSupported false 静默降级）
  ui/Design.kt            设计系统（Fluent 暗色令牌 Palette/Type/Space/Radius/Motion + 滚动条容器）
  ui/Icons.kt             Fluent System Icons 图标体系（字体随包，字形按像素渲染成位图缓存）
  ui/Buttons.kt           Fluent 按钮体系（Material3 Button 的同签名替身、FluentButton/IconButton/Pivot）
  ui/Controls.kt          Fluent 输入控件（文本框/菜单/菜单项的 Material3 同签名替身、下拉选择框）
  ui/Markdown.kt          原生 Markdown（嵌套/任务列表、真表格、代码围栏、行内富文本）
  ui/DeepUpdatePrompt.kt  深更新 agent prompt：文件/区域清单从引擎计划派生
  ui/AiActivitySheet.kt   只读 AI 操作日志弹窗（筛选、展开、清空；无输入/发送）
  ui/AppModel.kt          数据编排（每源一份 LoadState；路由；写操作留结果；C2 轮询；定时更新；AI 日志）
  ui/DashboardView.kt     仪表盘（hero 双轨更新 + KPI/语言/里程碑/活跃 + 扫描单入口 + 时间窗筛选）
  ui/BoardView.kt         看板（引擎状态分列；读不出单列；分支不全如实披露）
  ui/MilestonesView.kt    里程碑（CRUD + 破坏动作确认）
  ui/ConfidencePages.kt   置信度/补丁结果区（作为代码图谱可选评估包复用，无独立侧栏入口）
  ui/GraphPages.kt        代码图谱/架构图两页（跟仓库走的路由页；render 回执解析 + 产物缓存）
  ui/HtmlWebView.kt       JCEF 装载状态机 + WebView 组件（量到真实尺寸再装载；经 navigator）
  ui/JcefBundle.kt        JCEF 原生包钉版（版本/下载源/平台表）
  ui/DashScope.kt         仪表盘派生文案纯函数（KPI/筛选/里程碑卡）
  ui/ProjectDetailView.kt 项目详情（三源 + git 六操作 + 图谱入口 + 更新）
  ui/ScanSheet.kt         扫描单（路径三态 + 逐项目新增/已在册推导 + 覆盖披露）
  ui/Automation.kt        定时更新配置（settings.conf update.* 独立节读写）
  ui/SearchFilter.kt      侧栏搜索纯函数（过滤/两态空因/resultSummary）
  ui/ShortcutMap.kt       窗口级快捷键单点声明 + AWT 层统一接管 + 动作执行唯一出口 runShortcut
  ui/AiViews.kt           AI 设置页 + 对话页 + 设置四 tab（通用含语言选择器/关于含四文档）
  ui/L10n.kt              多语言单例（t(key)/语言状态/回退链 当前→en→key/settings.conf 读写）
  ui/L10nTables.kt        四语言表 + 四文档（GENERATED：gen_l10n.py 从 mac 基准生成，勿手改）
  ui/L10nCmpKeys.kt       CMP 特有键四语言（cmp. 前缀；以 zh 为源补 en/zh-TW/ja）
src/jvmTest/kotlin/
  engine/ContractTest.kt        fixtures 契约回归（真实引擎输出，缺必知键=契约过旧）
  ui/ConfidencePagesTest.kt     置信度/补丁体检判据（17 条：含覆盖面摘要、按类别筛）
  ui/TypeScaleTest.kt           字号档判据（2 条：最小字号 ≥ 12sp、display 档等宽数字）
  ui/MotionTest.kt              动效令牌与层反馈判据（19 条：macOS 两档时长曲线、预乘插值不经过半透明黑、按下色逐皮肤保 4.5、
                                页签区间、骨架静态、解析缓存、确认框只执行一次、页面舞台无过渡、水波纹两道守卫、
                                动画层上不许再叠静态底色）
  ui/InteractionUiTest.kt       交互反馈离屏像素判据（13 条：层反馈逐态量、退场播完才撤、中途反悔接着淡回、
                                预乘淡入逐帧不发暗、侧栏层悬停/按下色、动画值只在绘制期读、选中胶囊反馈、
                                下划线立即到位、骨架静态、进入过渡首帧）
  ui/AgentScrollTest.kt          agent transcript 自动滚动判据（不先跳末尾、半程在两端之间、200ms 后末项可见）
  ui/MarkdownTest.kt / ui/MarkdownRenderTest.kt  原生 Markdown 解析与结构渲染判据
  ui/DeepUpdatePromptTest.kt    深更新 prompt 覆盖缺失文件、AGENT.md 与 dry-run 草稿
  ai/AiOperationLogTest.kt      AI 日志顺序、上限、脱敏与外部 NDJSON 事件映射
  ui/AiActivitySheetTest.kt     AI 日志弹窗只读性与展开查看
  ui/GraphParseTest.kt          render 回执/路径提取/页头紧凑阈值/泳道标签对比度（按皮肤逐条量）判据（26 条）
  ui/IconAssetTest.kt           窗口图标判据：资源与 assets/icon/out 同一份字节、「森林谱系」几何配色、无第二份拷贝（3 条）
  ui/GraphHeaderLayoutTest.kt   图谱页头离屏布局判据（3 条：窄内容区标题单行、副标题让位、无回执时按钮仍在）
  ui/ScanSheetLogicTest.kt      扫描单判定判据（10 条）
  ui/CommitFormTest.kt          提交类型前缀判据（5 条）
  ui/SearchFilterTest.kt        侧栏搜索判据（11 条）
  ui/ShortcutMapTest.kt         快捷键声明判据（8 条）
  ui/AutoUpdateSettingsTest.kt  自动化配置判据（9 条）
  ui/HeroUpdateScopeTest.kt     hero 双轨范围判据（6 条）
  sysint/TrayQuickViewTest.kt   托盘摘要行判据（4 条）
  ui/L10nTest.kt          多语言判据（13 条：键集四语言对齐缺键即红/占位符一致/回退链/切换读写/四文档分发）
  ui/BoardContractTest.kt       看板列分配与披露判据（6 条）
  ui/DesignRefinementTest.kt    设计令牌判据（含「三级文字在每种底色上 ≥ 4.5:1」）
  engine/EngineMirrorDriftTest.kt  引擎 JSON 镜像双向漂移（fixtures/真机正向/真机反向）
  engine/EngineExecTest.kt       引擎子进程执行（stdout 纯净/超时/分流）
  engine/WriteOutcomeTest.kt     写操作回执（失败不得报成成功）
  ui/MarkdownTest.kt            原生 Markdown 解析与行内样式
  ui/DashScopeTest.kt / ui/CommitCountScopeTest.kt / ui/AiConfigTest.kt  纯函数判据
  ai/AiTest.kt                  mock 通道工具循环 / URL 门 / conf 合并 / 必填校验
  sysint/SysIntTest.kt          Exec 转义 / 自启写盘 / 深链解析
  resources/fixtures/           status/dashboard/milestones/docs/journal/confidence/render
                          真实引擎 JSON/文本（fixtures 全部真跑落盘）
```

判据纪律：判据只增不减；`scripts/build.sh --test` 跨套件求和，`failed=0` 才算过。
