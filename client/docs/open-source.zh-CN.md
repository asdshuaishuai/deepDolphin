## 开源感谢

Canopy 基于以下开源项目构建——感谢这些项目及其社区的每一位贡献者。
各项目以其自身许可证发布；清单按用途分组、组内按名称排序。

### 运行时与界面

- **Kotlin Standard Library** — Apache License 2.0 — [github.com/JetBrains/kotlin](https://github.com/JetBrains/kotlin)
- **Compose Multiplatform**（Desktop / Foundation / Material3 / UI）— Apache License 2.0 — [github.com/JetBrains/compose-multiplatform](https://github.com/JetBrains/compose-multiplatform)
- **Koog** 1.4.0 — Apache License 2.0 — [github.com/JetBrains/koog](https://github.com/JetBrains/koog)（客户端内置 agent 执行框架）
- **Skiko（Skia for Kotlin）** — Apache License 2.0 — [github.com/JetBrains/skiko](https://github.com/JetBrains/skiko)（随附 Skia 及其第三方组件，完整声明见其仓库 THIRD_PARTY_NOTICES）

### 语言与异步

- **kotlinx.coroutines** 1.10.2 — Apache License 2.0 — [github.com/Kotlin/kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines)
- **kotlinx.serialization** 1.10.0 — Apache License 2.0 — [github.com/Kotlin/kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization)

### 网络

- **Ktor** 3.3.3 — Apache License 2.0 — [github.com/ktorio/ktor](https://github.com/ktorio/ktor)
- **OkHttp**（Ktor 客户端引擎）— Apache License 2.0 — [github.com/square/okhttp](https://github.com/square/okhttp)

### 网页渲染（热力图 / 架构图）

- **Compose WebView Multiplatform** 2.0.3 — Apache License 2.0 — [github.com/KevinnZou/compose-webview-multiplatform](https://github.com/KevinnZou/compose-webview-multiplatform)
- **KCEF / JCEF / CEF（Chromium Embedded Framework）** — 运行时按需获取；JCEF 为 LGPL-2.1 与 Apache-2.0 双许可，CEF 为 BSD-3-Clause，Chromium 内部组件各自许可——详见 [datlag/KCEF](https://github.com/datlag/KCEF) 与 [JetBrains/jcef](https://github.com/JetBrains/jcef) 的仓库声明

### 引擎与外部工具

- **Cambium** — 仓颉语言项目群进度引擎（本产品的内核）
- **OpenCodeReview** — Apache License 2.0 — [github.com/alibaba/open-code-review](https://github.com/alibaba/open-code-review)（引擎随附的委托 sidecar：文件筛选与规则解析只用其 delegate 模式，不调用 LLM）
- **git** — 版本控制（引擎的核心依赖）
- **curl** — HTTP 请求（引擎的 AI 调用依赖）

### 模型目录

- **[models.dev](https://models.dev)** — AI 模型元数据目录（provider / model / 成本 / 能力），AI 集成使用
