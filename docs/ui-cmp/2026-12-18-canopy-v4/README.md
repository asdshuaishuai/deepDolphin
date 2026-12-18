# v0.4 跨平台客户端实拍（2026-12-18）

> 圆角加强版：Fluent 面板 14dp / 模态 20dp / 胶囊控件 12dp / 小块 8dp（`Radius.panel/overlay/controlLg/tile`）；
> 全部截图已按新圆角重拍。

**本轮设计稿内部对齐后的最终证据**。真窗口截图由 `DISPLAY=:0` 下以隔离配置
（`XDG_CONFIG_HOME=/tmp/d4cfg`，`app.skin=fluent`，不动用户真实配置）启动 `gradlew run` 后，
按**窗口 ID** 捕获（`import -window <id>`），不是屏幕合成结果；窗口 1270×830。
桌面上存在可视图层 `dde-lock` 全屏窗口，因此全程**未发送任何键鼠输入**：各视图通过深链参数启动
（`--section dashboard`、`--section milestones`、`--project vtest`、`--section settings`）。
截图主题为设计稿默认的 **Fluent 暗色**（用户本机配置原本是 `brutal`，采集时用临时 XDG 配置隔离）。

- `overview.png` — 综合预览：38dp 顶栏 + 232dp 侧栏 + 48dp 内容条（面包屑 / Ctrl+K 跳转胶囊 / 默认 Agent 胶囊 / 刷新）；
  页头 eyebrow + 标题 + 汇总 + 时间窗分段 / 重新索引 / 添加扫描；4 张 KPI（里程碑卡右侧进度环）；
  左列两列仓库预览卡（首尾字母头像、状态胶囊、4 枚自适应任务 chip、5 格任务白板条、最近动态 + 打开任务画布）；
  右栏 292dp 三卡（需要处理 / Agent 线程 / 里程碑）；底部语言分布 + 近 7 天活跃柱。
- `milestones.png` — 里程碑：eyebrow + 标题 + 计数副说明 / 添加里程碑；全部 / 进行中 / 已达成分段桶与仓库下拉；
  左列表 100dp 卡（首尾字母头像、状态胶囊、截止 + 提交元信息、tag 状态、打开画布链接、可标记达成）与 accent 选中描边；
  右详情 292dp（元信息凹槽：仓库 / 标签 / 截止 / 提交以来 / 达成时间，描述，标记达成 / 放弃 / 删除）。
  引擎未披露完成项比例，因此不画假 `0 / 3 项完成` 与假进度百分比。
- `canvas.png` — 仓库任务画布：900×620 白板世界，左列 RAIL 更新轨（浅/深更新行动条 + 执行者 Canopy Agent）、
  PORTAL 图谱入口（迷你热力格 + 代码图谱 / 架构图两个独立页入口）、NOTE 暖色便签、回执印章；
  中右两列 AGENT THREAD 卡（空态 / 活跃态 / 内联权限卡，允许一次 · 始终允许 · 拒绝）、
  底部 STACK 文档堆 / PULSE 2×2 仓库脉搏（覆盖率缺字段显示 ?）/ LEDGER 最近提交 + 可点 git 操作胶囊；
  页头 50dp 仓库身份卡 + 「任务白板 − 96% + 适应 整理」工具条；底部提示行。世界用 requiredSize 脱离父约束，
  1024 窄窗也不会截断白板。
- `prefs.png` — 偏好设置（Agent 与执行）：窗口内模态 866×610、180dp 分类栏、底层外壳 `blur(8dp)` + 遮罩；
  首项内置 `Canopy Agent`（默认、可连接）展开卡（radio、能力标签、元信息网格、模型渠道与密钥子页入口、
  只读（默认）/允许工作区（写入）权限瓦片）；其后单列表 7 个本机 ACP 探测结果（就绪 4 / 7：Claude Agent、
  Command Code、MiniMax Code、Qoder CLI；Codex 需登录；Cline 缺平台二进制、pi ACP 缺 pi；均显示原因与来源），
  顶部「浏览 ACP 注册表（46）… / 重新检测」，选中卡展开三档权限策略。
- `prefs-appearance.png` / `prefs-credits.png` / `prefs-general.png` — 由 `DesktopV4PrefsUiTest` 离屏渲染
  （`CANOPY_V4_CAPTURE=<目录>`，1024×768，背景在黑底）；外观四列 14 张材质缩略卡（`ThemePreview` 按每套皮肤字段
  重画桌布/面板/强调条，不是统一换色）、开源感谢 2 列 10 张许可卡 + 查看完整许可子页、通用语言/减少动效/自启动/定时更新。
- `theme-samples/` — 14 套主题 × 综合预览 / 任务画布（`760×?` 1024×768 离屏取证图，jpg），来自
  `SkinContrastAudit`（`CANOPY_SKIN_AUDIT_PAGES=dashboard,milestones,project`），可直观对照每套主题的桌布、
  透光、硬投影、柔软阴影、铬面网格、草地气泡、皮革、像素材质与圆角差异。

图谱页真窗口验证（上一轮已归档在 PLAN）：`compose-webview-multiplatform` 固定 1.9.40 后输出
`webview-laid-out` → `graph-webview-loaded` → `WEBVIEW_SCALE`；锁屏窗口存在，未在图谱内发送键鼠。

14 套主题体检结果（最终 3388 段文字）：**冲突（<3.0）0**；93 段偏弱（3.0–4.5，主要为 12sp 三级小字在嵌套半透明面上的
边界值；已把 RowSurface 上的说明文字升为次级色、把 D4Tag 语义底色透明度从 14% 降到 10%）。偏好 [settings]
页的遮罩下底层界面文字仍会被未合并语义树读成低对比（已知口径边界，见 `client/PLAN.md`）。
