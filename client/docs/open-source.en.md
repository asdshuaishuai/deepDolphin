## Open Source

Canopy is built on the following open-source projects — our thanks to every author and
community behind them. Each project is distributed under its own license; the list is
grouped by purpose and sorted by name within each group.

### Runtime & UI

- **Kotlin Standard Library** — Apache License 2.0 — [github.com/JetBrains/kotlin](https://github.com/JetBrains/kotlin)
- **Compose Multiplatform** (Desktop / Foundation / Material3 / UI) — Apache License 2.0 — [github.com/JetBrains/compose-multiplatform](https://github.com/JetBrains/compose-multiplatform)
- **Koog** 1.4.0 — Apache License 2.0 — [github.com/JetBrains/koog](https://github.com/JetBrains/koog)(in-client agent execution framework)
- **Skiko (Skia for Kotlin)** — Apache License 2.0 — [github.com/JetBrains/skiko](https://github.com/JetBrains/skiko) (bundles Skia and its third-party components; see THIRD_PARTY_NOTICES in the Skiko repository for the full statements)

### Language & Concurrency

- **kotlinx.coroutines** 1.10.2 — Apache License 2.0 — [github.com/Kotlin/kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines)
- **kotlinx.serialization** 1.10.0 — Apache License 2.0 — [github.com/Kotlin/kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization)

### Networking

- **Ktor** 3.3.3 — Apache License 2.0 — [github.com/ktorio/ktor](https://github.com/ktorio/ktor)
- **OkHttp** (Ktor client engine) — Apache License 2.0 — [github.com/square/okhttp](https://github.com/square/okhttp)

### Web Rendering (heat map / architecture)

- **Compose WebView Multiplatform** 2.0.3 — Apache License 2.0 — [github.com/KevinnZou/compose-webview-multiplatform](https://github.com/KevinnZou/compose-webview-multiplatform)
- **KCEF / JCEF / CEF (Chromium Embedded Framework)** — fetched on demand; JCEF is dual-licensed LGPL-2.1 / Apache-2.0, CEF is BSD-3-Clause, and Chromium's internal components carry their own licenses — see the repository statements at [datlag/KCEF](https://github.com/datlag/KCEF) and [JetBrains/jcef](https://github.com/JetBrains/jcef)

### Engine & External Tools

- **Cambium** — the Cangjie project-suite progress engine (this product's core)
- **OpenCodeReview** — Apache License 2.0 — [github.com/alibaba/open-code-review](https://github.com/alibaba/open-code-review) (delegate sidecar bundled with the engine; only its delegate mode is used for file selection and rule resolution — no LLM calls)
- **git** — version control (a core engine dependency)
- **curl** — HTTP requests (the engine's AI integration)

### Model Catalog

- **[models.dev](https://models.dev)** — AI model metadata catalog (provider / model / cost / capabilities), used by the AI integration
