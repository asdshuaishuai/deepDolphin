import java.io.File
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

// Canopy — Cambium 引擎的跨平台桌面客户端（Compose Multiplatform / BUI 能力的承接者）。
//
// 能力基准：PLATFORM-CHARTER.md C1–C11；对位实现参考 archive/bui（Rust + blenderui）
// 与 macos/（SwiftUI 基准）。引擎访问唯一通路：`cambium <命令> --json` 子进程。

plugins {
    kotlin("multiplatform") version "2.5.0"
    id("org.jetbrains.compose") version "1.13.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.5.0"
}

group = "com.canopy"
version = "0.1.0"

kotlin {
    jvmToolchain(21)
    jvm()

    sourceSets {
        val jvmMain = getByName("jvmMain") {
            dependencies {
                implementation("org.jetbrains.compose.ui:ui-desktop:1.13.0")
                implementation("org.jetbrains.compose.foundation:foundation-desktop:1.13.0")
                implementation("org.jetbrains.compose.material3:material3-desktop:1.13.0")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.10.0")
                // 内置 agent 执行框架：工具循环、事件、取消与 MCP 接入由 Koog 承担。
                implementation("ai.koog:koog-agents-jvm:1.4.0")
                // WebView（JCEF/CEF）：只用于代码图谱 / 架构图两页的引擎 HTML 产物。
                // 版本钉在 1.9.40：2.0.3 与当前 Compose 1.13 / SwingPanel 组合后 onSizeChanged 不触发，
                // 图谱页整页空白（2026-12-18 真窗口复现）；1.9.40 在同环境完成 webview-laid-out → loaded。
                implementation("io.github.kevinnzou:compose-webview-multiplatform:1.9.40")
                // WebView 的离屏渲染靠 JOGL；KCEF 只带主 jar，**各平台本地库必须显式声明**。
                // 二次验证抓到：缺本地库时 WebView 一组合就抛 UnsatisfiedLinkError(gluegen_rt)——
                // 此前被 WebRuntime 状态永不就绪的 bug 挡着，页面只显示空白，错误从未露出。
                // 目前只声明并验证了 linux-amd64（本客户端的打包目标平台）；其它平台未验证、不声明。
                runtimeOnly("org.jogamp.gluegen:gluegen-rt:2.5.0:natives-linux-amd64")
                runtimeOnly("org.jogamp.jogl:jogl-all:2.5.0:natives-linux-amd64")
                // KCEF 的下载地址解析器依赖 Ktor；与 Koog 1.4.0 对齐到同一版本，避免同类两个版本上类路径。
                implementation("io.ktor:ktor-http:3.3.3")
                implementation("io.ktor:ktor-client-core:3.3.3")
            }
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            // Compose 自带的界面测试构件（离屏渲染 + 语义树）：只给「逐皮肤对比度体检」
            // （SkinContrastAudit）用——不建窗口就能把每套皮肤画成位图，逐段文字量对比度。不进发行包。
            implementation("org.jetbrains.compose.ui:ui-test-junit4:1.13.0")
        }
    }
}

// 应用图标：全平台唯一的一套在 assets/icon/（母版 mark.svg → make-icons.py 导出 out/）。
// 客户端不从资源目录里拿自己的一份——窗口图标在构建时从 out/ 并进资源，仓内不留第二份拷贝
//（判据：assets/icon/check-icon.sh 第 7–9 步）。少掉这段接线的症状：窗口与任务栏落到
// Compose 自带的 Kotlin 图标上，安装器的桌面项指向打包器的默认图。
val appIconRoot = projectDir.parentFile.resolve("assets/icon/out")
tasks.named<org.gradle.api.tasks.Copy>("jvmProcessResources") {
    from(appIconRoot.resolve("png/256.png")) {
        into("icon")
        rename { "canopy.png" }
    }
    // models.dev 随包快照：无网络时设置页仍能列出 provider/model；运行时再异步刷新。
    from(projectDir.parentFile.resolve("assets/models/models-dev.json")) {
        into("models")
    }
}

// 桌面应用入口：gradle run 直接启动真窗口；nativeDistributions（jpackage 打包）在分发批次补。
compose.desktop.application {
    mainClass = "canopy.MainKt"
    // KCEF/JCEF（C6 收尾批：Markdown WebView）在 JDK17+ 完成反射初始化需要这两个 add-opens。
    // application.jvmArgs 落进 jpackage 的 --java-options（deb 分发同样生效）+ run 任务。
    jvmArgs("--add-opens", "java.desktop/sun.awt=ALL-UNNAMED")
    jvmArgs("--add-opens", "java.desktop/java.awt.peer=ALL-UNNAMED")
    // GC 用 ZGC（2026-01-02）：默认 G1 在 8GB 堆下一次 young 回收停 15–58ms、整堆回收停到 163ms
    // （JFR 实测：15 秒 24 次、累计 916ms），落进 260ms 的弹层动画里就是掉 2–10 帧；ZGC 同一序列
    // 累计停顿 0.2ms、最差 0.05ms。代价是并发标记占一点 CPU、驻留内存看着大（多重映射），对桌面 UI 值。
    jvmArgs("-XX:+UseZGC")
    nativeDistributions {
        modules("java.instrument", "java.management")
        targetFormats(org.jetbrains.compose.desktop.application.dsl.TargetFormat.Deb, org.jetbrains.compose.desktop.application.dsl.TargetFormat.AppImage)
        packageName = "canopy"
        packageVersion = "0.1.0"
        vendor = "Canopy"
        description = "Cambium 引擎的跨平台桌面客户端（Compose Multiplatform）"
        linux {
            menuGroup = "Development"
            shortcut = true
            // 打包器把它拷成应用镜像里的 lib/canopy.png；scripts/install-user.sh 写的桌面项 Icon= 指的就是这个文件
            iconFile.set(appIconRoot.resolve("png/512.png"))
            // ⚠ 这里不能写 startupWMClass：Compose Gradle 插件 1.7.3 的 Linux DSL 没有这个属性
            //   （写了脚本编译就失败）。窗口的 WM_CLASS 实测是 canopy-MainKt（AWT 按主类名生成），
            //   与 desktop 文件名不一致——任务栏归组靠窗口管理器的模糊匹配，未验证。
        }
        // Windows / macOS 的包图标：同一套 out/ 产物。本机只打 deb / AppImage，这两段留给在相应平台上打包时用
        windows {
            iconFile.set(appIconRoot.resolve("AppIcon.ico"))
        }
        macOS {
            iconFile.set(appIconRoot.resolve("macos/AppIcon.icns"))
        }
    }
}


// ProGuard 7.2.2（CMP 1.7.3 默认）吃不了 JDK21 class（65.0）且插件 classpath 项目级
// 无法升级——禁用 proguard 任务，launcher 主 jar 显式指回未混淆产物（jpackage 合法输入）。

// 禁 proguard：输入断链修补——packageRelease* 的 launcherMainJar 由 proguard 输出改为
// build/libs 的原 jar（tasks.withType 在配置期改 @InputFile 路径）。
// proguard 禁用 + 输出占位：proguard 任务 disabled 后 package 任务仍校验其输出路径存在——
// 用 finalizer 化的拷贝把原 jar 放到 proguard 的期望输出位置（对抗插件 DSL 的最小侵入法）。
tasks.matching { it.name.startsWith("proguard") }.configureEach {
    enabled = false
    doLast {
        val outDir = File(layout.buildDirectory.get().asFile, "compose/tmp/main-release/proguard")
        outDir.mkdirs()
        val src = File(layout.buildDirectory.get().asFile, "libs/canopy-client-jvm-0.1.0.jar")
        val dst = File(outDir, "canopy-client-jvm-0.1.0.jar")
        src.copyTo(dst, overwrite = true)
    }
}
tasks.matching { it.name == "jvmJar" }.configureEach {
    doLast {
        val outDir = File(layout.buildDirectory.get().asFile, "compose/tmp/main-release/proguard")
        outDir.mkdirs()
        val src = File(layout.buildDirectory.get().asFile, "libs/canopy-client-jvm-0.1.0.jar")
        val dst = File(outDir, "canopy-client-jvm-0.1.0.jar")
        src.copyTo(dst, overwrite = true)
    }
}

// KCEF/JCEF 的 add-opens 兜底：确保本地 gradle run（JavaExec）也带上（jvmTest 是 Test 任务，
// 不属于 JavaExec，不受影响）。与上面 application.jvmArgs 双保险。
tasks.withType(org.gradle.api.tasks.JavaExec::class.java).configureEach {
    jvmArgs("--add-opens", "java.desktop/sun.awt=ALL-UNNAMED")
    jvmArgs("--add-opens", "java.desktop/java.awt.peer=ALL-UNNAMED")
    jvmArgs("-XX:+UseZGC")   // 与 application.jvmArgs 同一套（见上）
}
