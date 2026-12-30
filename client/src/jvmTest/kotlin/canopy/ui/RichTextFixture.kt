// RichTextFixture.kt —— 文档渲染的样板：一张卡片里的全构件 Markdown + JSON 文件 + CSV 表格。
//
// 【给谁用】① 渲染判据（MarkdownRenderTest：画出来的墨色色相数）；② 逐皮肤对比度体检（SkinContrastAudit 的
// richtext 页）；③ 离屏实拍归档。不依赖本机引擎，任何机器都画得出来。真窗口实拍另见 docs/ui-cmp。

package canopy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val RICH_FIXTURE_MD = """# 项目说明

## 架构

客户端 `canopy` 只负责渲染，经 `cambium --json` 调引擎。详见 [文档](https://example.com/doc)。

### 判据

- 判据先行
  - 负控必须真红
- [x] 门禁禁用缓存
- [ ] 真窗口实拍

1. 编译
2. 测试

> 缺字段不回落成 0：引擎没说 ≠ 没有。

| 命令 | 作用 |
|---|---|
| `cambium scan` | 扫描 |
| `cambium docs` | 文档 |

```kotlin
fun main() {
    val n = 42
    println("hi")
}
```

```json
{"name": "canopy", "n": 1, "ok": true}
```

```diff
@@ -1,2 +1,3 @@
 context
-old line
+new line
```

---
"""

internal const val RICH_FIXTURE_JSON = """{
  "name": "canopy",
  "version": "0.1.0",
  "private": true,
  "scripts": { "test": "gradle jvmTest", "run": "gradle run" },
  "deps": ["compose", "coroutines", "serialization"]
}
"""

internal const val RICH_FIXTURE_CSV = "name,role,lines\nMarkdown.kt,render,448\nSyntax.kt,lex,1578\nRichInks.kt,colors,80\n"

/** 画布文档面板同款字号（正文 12sp）：最小的一档，对比度最紧的一档。 */
internal val RICH_FIXTURE_STYLE = androidx.compose.ui.text.TextStyle(fontSize = 12.sp, lineHeight = 16.sp)

/** 样板页：皮肤材质上一行两张卡——左边整份 Markdown，右边上下叠 JSON 文件与 CSV 表格。整页控制在体检场景的 768 高之内（实拍不被截）。 */
@Composable
internal fun RichTextFixture() {
    // 与 Main.kt 的真窗口同构：SkinBackdrop 先铺材质，内容画在它上面
    Box(Modifier.fillMaxSize()) {
        SkinBackdrop(Modifier.fillMaxSize())
        Row(Modifier.fillMaxSize().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            GlassCard(Modifier.width(660.dp)) {
                DocumentText(file = "README.md", content = RICH_FIXTURE_MD, modifier = Modifier.fillMaxWidth(), style = RICH_FIXTURE_STYLE)
            }
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                GlassCard(Modifier.width(290.dp)) {
                    DocumentText(file = "package.json", content = RICH_FIXTURE_JSON, modifier = Modifier.fillMaxWidth(), style = RICH_FIXTURE_STYLE)
                }
                GlassCard(Modifier.width(290.dp)) {
                    DocumentText(file = "files.csv", content = RICH_FIXTURE_CSV, modifier = Modifier.fillMaxWidth(), style = RICH_FIXTURE_STYLE)
                }
            }
        }
    }
}
