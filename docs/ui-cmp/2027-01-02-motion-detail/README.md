# 跳转与细节尺寸批（2027-01-02）

用户：「接下来就是你找找 kotlin 相关的 skill，对他的动画和流畅度还有特效做细节优化了，主要是跳转还有一些细节尺寸」。
按 skill 准则（`review-animations` / `animation-performance` / `interrupt-ui` / `fix-layout-shift` /
`ui-ux-pro-max` jetpack-compose 规则）：只给新进入内容做短促入场、只动 alpha + translation、方向与导航顺序一致、
尊重减少动态效果、不做双组合。

实拍为隔离实例（`XDG_CONFIG_HOME` / `XDG_CACHE_HOME` / `DEEPGIT_HOME` 全部指向 `/tmp` 副本，Fluent 皮肤、zh-CN，
1270×830，窗口 ID `0x06a00007`，`import -window` 按窗口取图；操作前确认 `LockedHint=no` 且所有 `dde.lock` 窗口
`IsUnMapped`）。未读写用户真实配置或进度；静态图只证明最终版面，动态节奏由 `DesktopMotionTest` 手动推帧时钟钉住。

- `01-overview.png` — 综合预览：页面标题统一 24sp；侧栏「综合预览」（选中）与「里程碑」（未选中）的图标 / 标题左缘对齐
  （选中指示槽常驻，不再因选中把文字推右 6dp）；时间跨度分段控件（全量 / 近 30 天 / 近 7 天）与里程碑桶共用 `D4Segmented`。
- `02-milestones.png` — 里程碑页：标题 24sp 与综合预览同档；状态桶（全部 1 / 进行中 1 / 已达 0）同一分段控件尺寸；
  右详情 292dp。
- `03-prefs.png` — 偏好设置模态：页签底色 / 描边改为绘制期动画，页签切换新内容 120ms 淡入 + 4dp 上浮。

**未动（已知边界）**：1270×830 下综合预览三个仓库的第二行仍被列表视口截去下半张（见 `client/PLAN.md`「提交速度卡」
一节的已知状态，需要单独一批配滚动提示/整列滚的判据）。
