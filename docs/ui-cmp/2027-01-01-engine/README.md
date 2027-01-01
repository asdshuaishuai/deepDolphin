# 2027-01-01 · 引擎强化批落地：gameflow 代码图谱页（捆绑引擎 dev `b964cc2`）

真窗口实拍，Aero 皮肤，1600×1000。`01-graph-gameflow-new-engine.png`：深链 `canopy --section graph --project gameflow`
直达代码图谱页——6 个模块（tools / scripts / game / cmd / frontend / internal）、541 文件 · 6344 符号、项目综合置信度 63/100、
1196 个疑点、6 节点 · 10 关系，右侧置信度分析报告齐全。产物是新版引擎在真实 store 上出的
（`render index gameflow` 7.1 秒，18.6MB）。

这一张同时是两件事的见证：

- **解码快速路径**（引擎 `fromUtf8Lossy` 先试严格的 `String.fromUtf8`）：同一个仓库 `render index` 复用路径
  7.8–8.3s → 3.8–3.9s，`--force` 产物 md5 与旧引擎一致。页面里看到的图与升级前逐字节相同。
- **捆绑引擎启动器补 `cjHeapSize`**（既有缺陷，这轮真窗口核验才抓到）：启动器没给仓颉运行时设堆上限，默认堆偏小，
  gameflow 这种 18MB payload 一点「刷新」就 `OutOfMemoryError`——对外只报一句「内部错误」，`--verbose` 才看得到；
  旧引擎同样崩（隔离副本上复跑确认）。gameflow 的 `render/` 目录 12-17 之后一直空着就是这个原因。
  判据 `EngineLauncherScriptTest`（负控：去掉那一行 → 红）。

取图方式：当时屏幕是锁着的（`dde.lock` 全屏窗口在最上层），按规矩**不发键鼠**——以深链起应用直达图谱页、
用窗口管理器调整尺寸、按窗口 ID `import -window` 取图，全程零输入。产物本身由引擎 CLI 在真实 store 里出
（等同点「刷新」，只写引擎自己的缓存目录，不碰仓库）。

## 同日稍后：JSON 解析器提速后的同一页（`02-graph-gameflow-json-parser.png`）

引擎 dev `0f69534`（I.17 下半场：重复键查重走哈希索引、字符串整段切片），捆绑引擎重打后的装机版，深链同页、1270×830、
未锁屏、零键鼠。图与 `01` 逐项相同：6 个模块、541 文件 · 6344 符号、63/100、1196 疑点、6 节点 · 10 关系——
解析器提速不改任何输出（引擎侧「解析结果与独立编码器互逆」3000 样本钉住）。进页等待（探测走 `render index` 复用路径）
wall 4.1s → 1.45s（安静时）。
