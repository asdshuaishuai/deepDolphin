# 失败态的重试区 + 结构化失败回执（2026-12-31）

> 对应台账：[`client/PLAN.md`](../../../client/PLAN.md)「失败态的重试区」。
> 用户原话（实拍深更新卡在 `git pull --ff-only` 的网络错误）：「git 操作失败了，可以给一个重试区间，毕竟很多时候是真的网络不好」。

## 真窗口（`real/`）

安装包 `13113a2`，窗口 1600×1000，按窗口 ID 取图，动键鼠前过三重锁屏校验；皮肤是用户当时选的 Aero。
触发方式：gameflow 的 Git 面板点「Unstash」（没有贮藏条目，确定失败、不写仓库）。

| 文件 | 看什么 |
| --- | --- |
| `00-before-envelope-fix.png` | 修回执之前的样子：失败原因只有「引擎退出码 1：{」——引擎给的原因被丢掉；重试区已经在了 |
| `01-git-unstash-failed-with-retry.png` | 修后：回执是引擎原话「未发现贮藏条目。」，下面重试区「按同样的参数再跑一次；再失败就看上面的原因。」+「重试 unstash」 |

网络问题的提示语（「看着像网络问题…通常就能过」）需要一次真的网络失败才拍得到；它由离屏取证与判据覆盖。

## 离屏取证（`offscreen/`，`CANOPY_CANVAS_CAPTURE` + `DesktopCanvasUiTest.failedRunsAndGitOps…`）

`01-agent-deep-failed.png`：深更新失败的 Agent 面板——步骤块下重试区「看着像网络问题（解析不了主机 / 连接被掐 / TLS）——
按同样的参数再跑一次通常就能过。」+「重试深更新」，下面是收拢的执行日志。
`02-git-pull-failed.png`：Git 面板 pull 失败 + 「重试 pull」。离屏截图会把过期图层叠印，看子面板即可。
