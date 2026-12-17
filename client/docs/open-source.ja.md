## オープンソース

Canopy は以下のオープンソースプロジェクトの上に成り立っています——各プロジェクトの
作者とコミュニティの皆様に感謝します。各プロジェクトはそれぞれのライセンスの下で
提供されており、一覧は用途ごとに分類し、グループ内は名前順に並べています。

### 実行環境と UI

- **Kotlin Standard Library** — Apache License 2.0 — [github.com/JetBrains/kotlin](https://github.com/JetBrains/kotlin)
- **Compose Multiplatform**（Desktop / Foundation / Material3 / UI）— Apache License 2.0 — [github.com/JetBrains/compose-multiplatform](https://github.com/JetBrains/compose-multiplatform)
- **Koog** 1.4.0 — Apache License 2.0 — [github.com/JetBrains/koog](https://github.com/JetBrains/koog)（クライアント内蔵の agent 実行フレームワーク）
- **Skiko（Skia for Kotlin）** — Apache License 2.0 — [github.com/JetBrains/skiko](https://github.com/JetBrains/skiko)（同梱の Skia とサードパーティコンポーネントの完全な表記は、Skiko リポジトリの THIRD_PARTY_NOTICES を参照）

### 言語と非同期

- **kotlinx.coroutines** 1.10.2 — Apache License 2.0 — [github.com/Kotlin/kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines)
- **kotlinx.serialization** 1.10.0 — Apache License 2.0 — [github.com/Kotlin/kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization)

### ネットワーク

- **Ktor** 3.3.3 — Apache License 2.0 — [github.com/ktorio/ktor](https://github.com/ktorio/ktor)
- **OkHttp**（Ktor クライアントエンジン）— Apache License 2.0 — [github.com/square/okhttp](https://github.com/square/okhttp)

### WebView 描画（ヒートマップ / アーキテクチャ図）

- **Compose WebView Multiplatform** 2.0.3 — Apache License 2.0 — [github.com/KevinnZou/compose-webview-multiplatform](https://github.com/KevinnZou/compose-webview-multiplatform)
- **KCEF / JCEF / CEF（Chromium Embedded Framework）** — 必要に応じて実行時に取得；JCEF は LGPL-2.1 と Apache-2.0 のデュアルライセンス、CEF は BSD-3-Clause、Chromium 内部コンポーネントは各々のライセンス——詳細は [datlag/KCEF](https://github.com/datlag/KCEF) と [JetBrains/jcef](https://github.com/JetBrains/jcef) のリポジトリ声明を参照

### エンジンと外部ツール

- **Cambium** — Cangjie 言語のプロジェクト群進捗エンジン（本製品のコア）
- **OpenCodeReview** — Apache License 2.0 — [github.com/alibaba/open-code-review](https://github.com/alibaba/open-code-review)（エンジンに同梱される委譲 sidecar：ファイル選別とルール解決に delegate モードのみを使用し、LLM は呼び出しません）
- **git** — バージョン管理（エンジンの中核依存）
- **curl** — HTTP リクエスト（エンジンの AI 連携）

### モデルカタログ

- **[models.dev](https://models.dev)** — AI モデルメタデータカタログ（provider / model / コスト / 能力）、AI 連携で使用
