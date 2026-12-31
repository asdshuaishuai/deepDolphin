# 文档渲染多色化实现取证（2026-12-31）

> 对应台账：[`client/PLAN.md`](../../../client/PLAN.md)「文档渲染多色化」一节。
> 本目录只存实现后的离屏取证与真窗口实拍，不改产品代码。

用户原话：「markdown 和各类文件格式的渲染，多彩色需要强化哦」。原状是 Markdown 基本单色（标题 / 代码 / 表格正文
同一个主文字色）、代码块没有语法着色、非 `.md` 的受管文档被当 Markdown 源码显示。本轮做了三件事：
墨色表 `RichInks`（唯一出处）、零依赖词法器 `SyntaxHighlighter`、按文件格式分派的 `DocumentText`。

## 1. 离屏取证（`offscreen/`）

样板页 `RichTextFixture`（`client/src/jvmTest/kotlin/canopy/ui/RichTextFixture.kt`）：皮肤材质上一行两张卡——
左边整份 Markdown（四级标题、行内代码、嵌套列表、任务框、有序列表、引用、表格、kotlin / json / diff 三个围栏、分隔线），
右边上下叠一份 JSON 文件与一张 CSV 表格。字号取画布文档面板的 12sp 档（最小、对比度最紧的一档）。
逐皮肤离屏画成位图并按语义树量每段文字的实际像素：

```sh
cd client
CANOPY_SKIN_AUDIT=/tmp/skin-audit CANOPY_SKIN_AUDIT_PAGES=richtext \
  ./gradlew --offline jvmTest --rerun-tasks --no-build-cache --tests '*SkinContrastAudit*'
```

- `<皮肤>.png` — 14 套皮肤各一张（`aqua` `neo` `clay` `neobrutal` `brutal` `frutiger` `skeuo` `vernacular` `minimal` 是浅色，
  `fluent` `glass` `liquid` `y2k` `aero` 是深色）。
- `report.tsv` — 每段文字一行：对比度 / 前景 / 背景 / 文字。`summary.txt` — 每套皮肤的冲突与偏弱计数。

**结果：14 套皮肤 × 44 段文字，冲突 0、偏弱 0。** 令牌级的对应判据是 `RichInkTest`（每个墨在它实际落在的面上
≥ 4.5:1：代码凹面、行内代码底片、diff 色带、表头凹面；七个色相两两色距 ≥ 0.10）。

### 派生前后（为什么语法墨不能照搬语义色）

`RichInkTest.copyingTheTokenInksWouldCollideInManySkins` 是对照组：皮肤自己的七个文字级墨里，**11 套皮肤至少有一对
撞色**——neobrutal 的强调色与黄相同（关键字 = 函数）、vernacular 的强调色与绿相同（关键字 = 字符串），glass / liquid 的
蓝与青色距只有 0.03。照搬令牌，这些皮肤上代码会塌成四五色。`deriveSyntaxInks` 让撞色的角色转色相（每次 30°）、
落定后按 4.5:1 保底；派生后 14 套皮肤的最小色距 ≥ 0.11（fluent 0.12、glass 0.11、vernacular 0.33）。

## 2. 真窗口实拍（`real/`）

重打安装包后启动 `canopy --section project --project gameflow`，窗口 1600×1000，按窗口 ID 取图（不从屏幕合成结果取）；
动键鼠前过三重锁屏校验。这组是留白纪律落地（`docs/ui-cmp/2026-12-31-spacing/`）之后重拍的，画面来自同一份安装包。

| 文件 | 画面 | 看什么 |
| --- | --- | --- |
| `01-board.png` | 主画板「适配」态（91%） | 文档堆四行；点文档行开窗 |
| `02-doc-window.png` | README 文档窗（场景里，85%） | 蓝色一级标题 + 同色细线、紫色二级标题、表格首列加粗、行内代码青字底片 |
| `03-doc-maximized.png` | 文档窗放大（铺满舞台，100% 重排） | 同一份 README 放大后的多色渲染；受管文档都是 `.md`，非 Markdown 格式的着色见离屏样板右列 |
| `04-two-docs.png` | README 与 AGENTS 两扇窗并排 | 一窗一份：AGENTS 窗里嵌套列表四色圆点、加粗标签、行内代码、带语言标签的代码块、斜体说明 |

