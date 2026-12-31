# 非 Fluent 皮肤真窗口实拍（2026-12-31）

> 对应台账：[`client/PLAN.md`](../../../client/PLAN.md)「非 Fluent 皮肤真窗口实拍 + 旧根页面不可达的核实（遗留项清理）」。
> 此前真窗口实拍只有 Fluent 暗色；透光皮肤的白侧栏问题当初就是真窗口抓到、离屏体检看不到的。

## 拍法

不发键鼠：把 `~/.config/canopy/settings.conf` 的 `app.skin` 改成目标皮肤 → `canopy --section …` 启动 → 窗口 1600×1000 →
`import -window <窗口ID>` 取图（不从屏幕合成结果取）→ 关掉。拍完把 `settings.conf` 还原并与备份逐字节核对（已核对一致）。
安装包 = `b04765a`（留白纪律 + ChipFill 之后）。每套皮肤两张：综合预览（`--section dashboard`）与项目画布（`--section project --project gameflow`）。

## 六套皮肤（`real/`）

| 皮肤 | 材质 | 看什么 |
| --- | --- | --- |
| `glass` | 透光 | 侧栏是暗的半透明层（不是白底）；卡内中性 chip 用凹槽底，浅字不压亮板 |
| `liquid` | 透光 | 同上；卡片外圈高光边不吃掉 24 的外框留白 |
| `aero` | 透光 | 同上；分段筛选「全部」选中态在亮玻璃上可辨 |
| `frutiger` | 浅色透光 | 黑字压浅卡；操作记录列右侧的浅蓝竖带是滚动条轨道（该皮肤令牌本就带色） |
| `minimal` | 浅色不透明 | 外框 24 / 内框 12 与 Fluent 同一棵树；「全部 7」选中态是下划线 |
| `neobrutal` | 不透明、直角粗描边 | 直角下留白不变；右栏三卡的硬阴影互相叠是这套皮肤的风格 |

逐张看过：没有贴边文字、没有被边框裁掉的文字、没有浅字压亮板。另外八套（neo / clay / brutal / y2k / skeuo / vernacular / aqua / Fluent）
与这六套共用同一套留白（布局与皮肤无关）与同一套对比度保底（`SkinTest` 逐套钉），本轮没单独拍。

## 没拍的

偏好模态、命令面板、各弹层需要点开（锁屏期间不发键鼠），这轮只有启动即达的两页；它们的逐皮肤对比度由 `SkinContrastAudit`
离屏量（fluent / glass / liquid / aero × settings + dashboard 冲突 0，见 `../2026-12-31-spacing/skins/`）。
