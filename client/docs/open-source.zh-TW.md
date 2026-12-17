## 開源感謝

Canopy 基於以下開源專案構建——感謝這些專案及其社區的每一位貢獻者。
各專案以其自身授權條款發布；清單按用途分組、組內按名稱排序。

### 執行環境與介面

- **Kotlin Standard Library** — Apache License 2.0 — [github.com/JetBrains/kotlin](https://github.com/JetBrains/kotlin)
- **Compose Multiplatform**（Desktop / Foundation / Material3 / UI）— Apache License 2.0 — [github.com/JetBrains/compose-multiplatform](https://github.com/JetBrains/compose-multiplatform)
- **Koog** 1.4.0 — Apache License 2.0 — [github.com/JetBrains/koog](https://github.com/JetBrains/koog)（用戶端內建 agent 執行框架）
- **Skiko（Skia for Kotlin）** — Apache License 2.0 — [github.com/JetBrains/skiko](https://github.com/JetBrains/skiko)（随附 Skia 及其第三方组件，完整声明见其仓库 THIRD_PARTY_NOTICES）

### 語言與非同步

- **kotlinx.coroutines** 1.10.2 — Apache License 2.0 — [github.com/Kotlin/kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines)
- **kotlinx.serialization** 1.10.0 — Apache License 2.0 — [github.com/Kotlin/kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization)

### 网络

- **Ktor** 3.3.3 — Apache License 2.0 — [github.com/ktorio/ktor](https://github.com/ktorio/ktor)
- **OkHttp**（Ktor 客户端引擎）— Apache License 2.0 — [github.com/square/okhttp](https://github.com/square/okhttp)

### 網頁渲染（熱力圖 / 架構圖）

- **Compose WebView Multiplatform** 2.0.3 — Apache License 2.0 — [github.com/KevinnZou/compose-webview-multiplatform](https://github.com/KevinnZou/compose-webview-multiplatform)
- **KCEF / JCEF / CEF（Chromium Embedded Framework）** — 运行时按需获取；JCEF 为 LGPL-2.1 与 Apache-2.0 双许可，CEF 为 BSD-3-Clause，Chromium 内部组件各自许可——详见 [datlag/KCEF](https://github.com/datlag/KCEF) 与 [JetBrains/jcef](https://github.com/JetBrains/jcef) 的仓库声明

### 引擎與外部工具

- **Cambium** — 倉頡語言專案群進度引擎（本產品的核心）
- **OpenCodeReview** — Apache License 2.0 — [github.com/alibaba/open-code-review](https://github.com/alibaba/open-code-review)（引擎隨附的委託 sidecar：檔案篩選與規則解析只用其 delegate 模式，不呼叫 LLM）
- **git** — 版本控制（引擎的核心依賴）
- **curl** — HTTP 請求（引擎的 AI 呼叫依賴）

### 模型目錄

- **[models.dev](https://models.dev)** — AI 模型元資料目錄（provider / model / 成本 / 能力），AI 整合使用
