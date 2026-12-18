# v0.4 跨平台客户端实拍（2026-12-18）

真窗口截图由 `DISPLAY=:0` 下启动 `gradlew run` 后，按**窗口 ID** 捕获（`import -window <id>`），
不是屏幕合成结果。桌面上存在可视图层 `dde-lock` 全屏窗口，因此全程**未发送任何键鼠输入**：
各视图通过深链参数启动（`--section milestones`、`--section project --project vtest`、`--section settings`、
`--section graph --project vtest`）。当前皮肤为用户配置的 `app.skin=brutal`（网页粗野主义）。

- `overview.png` — 综合预览：4 KPI（数字滚动 / 里程碑进度环）、最近活跃与时间窗、语言分布、提交构成、
  需要处理、Agent 线程、里程碑、仓库预览网格；页头「添加 / 扫描仓库」。
- `milestones.png` — 里程碑：搜索 / 仓库下拉 / 状态分段筛选、双栏列表与详情、真实操作（达成/放弃/删除/打开项目）。
- `canvas.png` — 仓库任务画布：更新轨道、图谱入口、项目说明便签、更新回执印章、Agent 线程、文档堆、
  仓库脉搏、最近日志八个物件；支持拖动平移 / 滚轮缩放。
- `prefs.png` — 偏好设置（Agent 与执行）：单列表首项内置 `Canopy Agent`（默认），其后按 ACP 注册表 v1.0.0
  （46 条）真实探测的本机结果：就绪 4 / 7 — Claude Agent（npx 缓存 adapter）、Command Code、MiniMax Code、
  Qoder CLI；Codex 需要登录（附认证提示）；Cline 缺少平台二进制、pi ACP 缺少 pi 可执行（均显示原因）。
  内置 Agent 的 provider / API Key 配置复用既有安全存储设置；无 Koog / 自动 / 系统后端下拉。
- `prefs-registry.png` — 展开「ACP 注册表（46）」目录后的偏好页：搜索框、逐项版本 / 分发方式 / 检测状态
  （就绪 / 需要登录 / 不可用 / 未安装）与安装命令提示；该图由离屏测试展开后归档。

图谱页真窗口验证：`--section graph --project vtest` 在固定 `compose-webview-multiplatform 1.9.40` 后
输出 `webview-laid-out` → `graph-webview-loaded` → `WEBVIEW_SCALE`；当前 vtest 引擎产物为 0 files，画布
只显示深色底，属产物内容而非空白回归。锁屏窗口存在，未在图谱内发送键鼠。

其他偏好分类（外观 14 主题材质卡 / 通用 / 开源感谢）由 `DesktopV4PrefsUiTest` 离屏截图验证
（`CANOPY_V4_CAPTURE=<目录>`，默认不落盘）；14 套主题的离屏对比度体检见 `client/PLAN.md` 本批一节。
