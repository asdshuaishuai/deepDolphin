// HtmlWebView.kt —— 图谱两页的 WebView 容器（mac GraphWebView.swift 的对位）。
//
// 【适用范围】用户定稿：只有热力图（代码图谱）/ 架构图走 WebView。引擎 `render index` /
// `render arch` 的交互 HTML 产物是正身，这里原样装载；其余 Markdown 一律原生渲染（Markdown.kt）。
// 【装载目标】HtmlSource 二选一：本机引擎落盘的 HTML 产物路径（file:// 直载，对位 mac 的
// loadFileURL——传输层纪律：不跨网络），或客户端拼好的完整 HTML 文档。
// 【首帧纪律】先不装内容，量到真实尺寸后再装载（产物初始化按视口取景，见 WebViewBody）。
// 【重载语义】对位 mac GraphWebView 的 Coordinator：源变化 → content 换新；同源仅
// reloadToken 变 → navigator.reload()（引擎重绘后路径不变也要刷新）；源与 token 都没变 → 不重复装载。
// 【装载失败/超时】如实给原因，调用方决定回退形态（不静默空白）。

package canopy.ui

import androidx.compose.runtime.Composable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.awt.LocalAwtWindow
import canopy.sysint.migratedDir
import com.multiplatform.webview.web.LoadingState
import com.multiplatform.webview.web.rememberWebViewNavigator
import com.multiplatform.webview.web.WebContent
import com.multiplatform.webview.web.WebView
import com.multiplatform.webview.web.WebViewNavigator
import com.multiplatform.webview.web.WebViewState
import dev.datlag.kcef.KCEF
import java.awt.GraphicsEnvironment
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 装载目标：引擎落盘的 HTML 产物绝对路径，或客户端拼好的完整 HTML 文档。 */
sealed interface HtmlSource {
    data class LocalFile(val path: String) : HtmlSource
    data class Content(val html: String) : HtmlSource
}

/** 一次装载请求的完整身份；source/token/垫片任一变化都会让旧完成事件失效。 */
private data class WebLoadKey(val source: HtmlSource, val token: Any?, val headScript: String?)

/**
 * 嵌入器外观 → 引擎产物的 prefers-color-scheme。
 * 架构图产物按 matchMedia('(prefers-color-scheme: light)') 选明暗；CEF 在 Linux 上只认 GTK 的
 * 暗色开关，deepin 的暗色不走它——不垫这一层时架构图是浅色，和暗色外壳撞在一起。mac 上
 * WKWebView 跟随系统外观，天然一致。命令行开关（--force-dark-mode 等）实测对它无效。
 * 垫片在文档任何脚本之前改写 matchMedia，产物打开即暗、不会先浅色闪一下；产物内的手动切换不受影响。
 */
internal const val DARK_SCHEME_SHIM: String =
    "(function(){var n=window.matchMedia;window.matchMedia=function(q){var m=n.call(window,q);" +
        "if(q.indexOf('prefers-color-scheme')>=0){Object.defineProperty(m,'matches'," +
        "{get:function(){return q.indexOf('light')<0;}});}return m;};})();"

private val HEAD_OPEN = Regex("<head[^>]*>", RegexOption.IGNORE_CASE)

/** 让位期间互操作节点停放处的横坐标：远在屏幕外（任何现实的显示器宽度之外）。 */
internal const val PARK_OFFSCREEN = 1 shl 20

/**
 * 离屏渲染的帧率上限。CEF 的 `windowless_frame_rate` 默认 **30**，整页的 rAF / CSS 过渡 / 画布重绘都被它钉在 30Hz
 * （2026-01-02 真窗口实测：拖滚轮驱动的重绘 30.0fps、慢帧 0、最差帧 34ms——不是跑不动，是被封顶）；java-cef 的
 * CefSettings 不透出这个设置，只有浏览器实例上的 `setWindowlessFrameRate`。
 * 取显示器刷新率，但**封顶 60**：离屏模式每一帧都要回到 Swing 的 EDT 上传纹理（与 Compose 共用这一条线程），
 * 高刷屏上要 100 时本机（100Hz）实测反而出慢帧——81fps、最差 40ms；要 60 时 59.7fps、慢帧 0。稳的 60 好过抖的 81。
 * 未知（0 / 负数）按 60，下限 30（不许比 CEF 默认还慢）。
 */
internal const val WINDOWLESS_FPS_CAP = 60

internal fun windowlessFrameRate(displayRefreshRate: Int): Int =
    (if (displayRefreshRate <= 0) WINDOWLESS_FPS_CAP else displayRefreshRate).coerceIn(30, WINDOWLESS_FPS_CAP)

/** 显示器刷新率（AWT 在 X11 下读 modeline；读不到回 0，由 [windowlessFrameRate] 兜底）。 */
internal fun displayRefreshRate(): Int = try {
    GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode.refreshRate
} catch (e: Exception) {
    0
}

/** 把垫片插进 <head> 的开头（没有 head 就放文档最前）——必须早于产物自己的任何脚本。 */
internal fun withHeadScript(html: String, script: String): String {
    val tag = "<script>$script</script>"
    val open = HEAD_OPEN.find(html)
    return if (open != null) html.replaceRange(open.range.last + 1, open.range.last + 1, tag) else tag + html
}

/**
 * 垫了脚本的产物落成一份可 file:// 直载的副本（应用缓存目录；内容没变就不重写）。
 * 为什么不走库的 loadHtml：它装的是 KCEF 内部的 file:///kcefbrowser/<id> 映射，本机实测
 * ERR_FILE_NOT_FOUND（原生与绑定配套之后依然如此）——这个栈里只有真实文件的 file:// 直载可靠。
 * 产物是引擎的零依赖单文件，挪目录不影响资源解析；也**不加 <base>**：架构图用
 * history.pushState 写 '#module=…'，基准 URL 一变就会抛 SecurityError。
 */
internal fun writeWrappedArtifact(path: String, headScript: String, cacheRoot: File): String {
    val body = withHeadScript(File(path).readText(), headScript)
    val out = File(File(migratedDir(cacheRoot, "canopy"), "graph").apply { mkdirs() }, wrappedName(path))
    if (!out.exists() || out.length() != body.toByteArray(Charsets.UTF_8).size.toLong() || out.readText() != body) {
        out.writeText(body)
    }
    return out.absolutePath
}

private fun wrappedName(path: String): String =
    java.security.MessageDigest.getInstance("SHA-1").digest(path.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) } + ".html"

/**
 * 装载一个源：本机文件走 file:// 直载（对位 mac 的 loadFileURL，不跨网络）。
 * [headScript] 非空时先落一份带垫片的副本再直载。
 * ⚠️ 必须经 navigator：库只在创建 browser 时读一次 state.content 的初始值，之后给
 * `webViewState.content` 赋值不会触发任何装载（真窗口诊断抓到：赋了 Url，页面纹丝不动）。
 */
private suspend fun WebViewNavigator.load(source: HtmlSource, headScript: String?) {
    val path = when {
        source !is HtmlSource.LocalFile -> return
        headScript != null -> withContext(Dispatchers.IO) { writeWrappedArtifact(source.path, headScript, cacheRoot()) }
        else -> source.path
    }
    loadUrl(File(path).toURI().toString())
}

private fun cacheRoot(): File = File(System.getenv("XDG_CACHE_HOME") ?: (System.getProperty("user.home") + "/.cache"))

/** 页面事件：加载完成（携带就势注入 JS 的句柄）/ 缩放核对 / 装载失败（携带如实原因）。 */
sealed interface HtmlWebEvent {
    /** 页面加载完成；evaluate = 在当前页面上执行 JS（量高、取标题等）。 */
    class Loaded internal constructor(
        val evaluate: (script: String, onResult: (String?) -> Unit) -> Unit,
    ) : HtmlWebEvent

    /**
     * 缩放核对：外壳的 density（1dp = 多少设备像素）对照页面的 devicePixelRatio（1 CSS px = 多少设备像素）。
     * 两者相等，内嵌内容才与外壳是同一把尺子；不等 = 内嵌内容整体偏大或偏小（显示缩放在两边的取法不同）。
     * 如实上报、不悄悄缩放任何一边——怎么对齐要在开了显示缩放的真机上定，这里保证不一致时看得见。
     */
    data class Scale(val hostScale: Float, val pageScale: Float) : HtmlWebEvent {
        /**
         * 偏差超过 8% 才算不一致：AWT 报的 dpi 是整数（150% 缩放 → 144dpi → density 1.44），
         * Chromium 取 1.5——这一档取整差（4%）每台 Windows 高分屏都有，不值得打扰。
         */
        fun mismatched(): Boolean = kotlin.math.abs(hostScale - pageScale) > 0.08f * maxOf(hostScale, pageScale)
    }

    /** 装载失败/超时（含主帧错误与 15s 看门狗触发）；why = 如实原因。 */
    data class Failed(val why: String) : HtmlWebEvent
}

/** KCEF 装载阶段（InitProgress 回调对位）：驱动兜底文案——首跑要下载二百多 MB，不能只说「装载中」。 */
enum class WebPhase(val key: String) {
    LOCATING("cmp.webview.phase.locating"),
    DOWNLOADING("cmp.webview.phase.downloading"),
    EXTRACTING("cmp.webview.phase.extracting"),
    INSTALLING("cmp.webview.phase.install"),
    INITIALIZING("cmp.webview.phase.initializing"),
}

/**
 * KCEF/JCEF 装载状态（每进程只尝试一次）。
 * 原生包钉在与 Java 绑定同源的 JBR 构建上（JcefBundle.kt 记了为什么必须钉）。
 * 判了停滞/失败也不杀装载线程——后台装完仍会翻 Ready，界面自动切换。
 */
object WebRuntime {
    sealed interface State {
        data object Init : State // 装载中（调用方先给兜底 UI）
        data object Ready : State // WebView 可用
        data class Failed(val why: String) : State // 装载失败/停滞（给原因）
    }

    /** 还没就绪时交给兜底槽的状态。 */
    sealed interface Pending {
        /** 装载中：text 按阶段如实说；pct 是下载进度 0..1（null = 不在下载阶段）。 */
        data class Loading(val text: String, val pct: Float?) : Pending

        /** 装载失败/停滞（后台可能仍在继续）。 */
        data class Failed(val why: String) : Pending
    }

    // ⚠️ 必须是 `by` 委托：原来写成 `val state = mutableStateOf(…)`，它是个 MutableState **对象**，
    // 下面 HtmlWebView 的 when (val s = WebRuntime.state) 三个 is 分支永远不匹配——
    // 图谱页因此一直空白：既不就绪、也不失败、连降级文案都不出（二次验证抓到，存在自组件诞生）。
    var state: State by mutableStateOf<State>(State.Init)
        private set

    private var phase: WebPhase? by mutableStateOf<WebPhase?>(null)

    /** 下载进度（0..1；null = 未知）。 */
    private var downloadPct: Float? by mutableStateOf<Float?>(null)

    @Volatile
    private var attempted = false

    /** 最近一次进度回调的时刻：停滞判据的基准（有进度就一直等）。 */
    @Volatile
    private var lastActivityNanos = System.nanoTime()

    private fun touch() {
        lastActivityNanos = System.nanoTime()
    }

    /** 当前兜底状态（装载中按阶段如实说）。 */
    fun pending(): Pending = when (val s = state) {
        is State.Failed -> Pending.Failed(s.why)
        else -> Pending.Loading(loadingText(), if (phase == WebPhase.DOWNLOADING) downloadPct else null)
    }

    private fun loadingText(): String {
        val p = phase ?: WebPhase.LOCATING
        return if (p == WebPhase.DOWNLOADING) {
            L10n.t(p.key, ((downloadPct ?: 0f) * 100).roundToInt())
        } else {
            L10n.t(p.key)
        }
    }

    suspend fun ensureReady() {
        if (attempted) return
        attempted = true
        // 安装目录按钉死的构建标识分子目录：换构建即换目录，不会复用到别的原生包
        // 品牌升级：旧的 ~/.cache/deepDolphin 整目录搬过来——WebView 原生包 400MB 在里面，不搬就得重新下载
        val installDir = File(migratedDir(cacheRoot(), "canopy"), "kcef/${JcefBundle.ID}")
        val pinned = JcefBundle.urlFor()
        Thread {
            try {
                KCEF.initBlocking(
                    builder = {
                        installDir(installDir)
                        download {
                            val url = pinned
                            if (url != null) {
                                custom("$url.checksum")
                                transformHttpResponse(JcefBundle.resolver(url))
                            } else {
                                // 未验证平台：KCEF 默认行为（追 JetBrainsRuntime 最新 release）
                                github()
                            }
                        }
                        progress {
                            onLocating { phase = WebPhase.LOCATING; touch() }
                            // KCEF 回调给的是 0..100 的百分数（实测抓到界面显示 3361%）；这里统一成 0..1
                            onDownloading {
                                downloadPct = (it / 100f).coerceIn(0f, 1f)
                                phase = WebPhase.DOWNLOADING
                                touch()
                            }
                            onExtracting { phase = WebPhase.EXTRACTING; touch() }
                            onInstall { phase = WebPhase.INSTALLING; touch() }
                            onInitializing { phase = WebPhase.INITIALIZING; touch() }
                            onInitialized { state = State.Ready }
                        }
                        settings { cachePath = File(installDir, "cache").absolutePath }
                    },
                    onError = { e ->
                        if (state is State.Init) {
                            state = State.Failed(e?.message ?: L10n.t("cmp.webview.unknownError"))
                        }
                    },
                    onRestartRequired = {
                        if (state is State.Init) {
                            state = State.Failed(L10n.t("cmp.webview.needRestart"))
                        }
                    },
                )
            } catch (t: Throwable) {
                if (state is State.Init) {
                    state = State.Failed(t.message ?: t.javaClass.simpleName)
                }
            }
        }.apply { isDaemon = true; name = "kcef-init" }.start()

        // 等就绪：有进度就一直等（首跑要下二百多 MB，网速不定）；连续无进度超过阈值才判停滞。
        // 下载阶段阈值短——网络断了很快能看出来；解压/安装/启动没有细粒度进度，阈值长。
        while (state is State.Init) {
            delay(250)
            val quiet = if (phase == WebPhase.EXTRACTING || phase == WebPhase.INSTALLING || phase == WebPhase.INITIALIZING) {
                SETUP_QUIET_MS
            } else {
                DOWNLOAD_QUIET_MS
            }
            if (System.nanoTime() - lastActivityNanos >= quiet * 1_000_000L) {
                state = State.Failed(L10n.t("cmp.webview.stalled", quiet / 1000))
                break
            }
        }
    }

    /** 下载阶段允许的最长无进度时间。 */
    private const val DOWNLOAD_QUIET_MS = 30_000L

    /** 解压/安装/启动阶段允许的最长无进度时间（一次性解出四百多 MB，慢盘上要几十秒）。 */
    private const val SETUP_QUIET_MS = 180_000L
}

/**
 * 通用 WebView：JCEF 就绪时装载 HtmlSource；未就绪/失败走 fallback 槽（调用方给降级 UI，
 * 如「装载中 + 阶段」「WebView 不可用 + 引擎产物路径」——不空白）。fillMaxSize 类尺寸由调用方 modifier 决定。
 *
 * @param source 装载目标；null = 还没有产物（本组件不渲染实体，调用方自管空态）
 * @param reloadToken 变更即强制重载（同源路径不变也要刷新；对位 mac reloadToken）
 * @param transparent 透明底：装载前的空白帧露出调用方底色（不闪白），产物自带背景盖在上面
 * @param onEvent 页面事件（加载完成带 JS 句柄 / 失败带原因）
 * @param headScript 插进产物 <head> 最前面的脚本（如 DARK_SCHEME_SHIM）；非空时先落一份带垫片的副本
 * @param fallback JCEF 未就绪/失败时的降级 UI 槽（收装载状态；不传则不渲染）
 */
@Composable
fun HtmlWebView(
    source: HtmlSource?,
    modifier: Modifier = Modifier,
    reloadToken: Any? = null,
    transparent: Boolean = false,
    onEvent: ((HtmlWebEvent) -> Unit)? = null,
    headScript: String? = null,
    fallback: (@Composable (WebRuntime.Pending) -> Unit)? = null,
) {
    LaunchedEffect(Unit) { WebRuntime.ensureReady() }
    when (val s = WebRuntime.state) {
        is WebRuntime.State.Ready ->
            WebViewBody(source, modifier, reloadToken, transparent, onEvent, headScript)
        else -> fallback?.invoke(WebRuntime.pending())
    }
}

/** WebView 实体：单实例；源/token 变化调度重载；加载完成回事件；看门狗兜底。 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)   // LocalAwtWindow：找宿主窗口里的 WebView AWT 组件
@Composable
private fun WebViewBody(
    source: HtmlSource?,
    modifier: Modifier,
    reloadToken: Any?,
    transparent: Boolean,
    onEvent: ((HtmlWebEvent) -> Unit)?,
    headScript: String?,
) {
    // 先不装内容（NavigatorOnly）：browser 在组合时就创建，那时还没布局——引擎产物的初始化脚本
    // 按当时的 innerWidth/innerHeight 取景（架构图的 fit()），布局完成后只重设画布不重新取景，
    // 结果节点偏在视野外，要点「复位」才回来。这里量到真实尺寸、过两帧让 resize 落到 browser
    // 之后再装载（真窗口实测抓到）。
    val webViewState = remember(transparent) {
        WebViewState(WebContent.NavigatorOnly).apply {
            // OSR：轻量绘制进 Compose（heavyweight 窗口在滚动列表里会画穿其他组件）；
            // 透明与否由调用方定；图谱产物自带底色不闪白
            webSettings.desktopWebSettings.offScreenRendering = true
            webSettings.desktopWebSettings.transparent = transparent
        }
    }
    val navigator = rememberWebViewNavigator()
    // 离屏渲染帧率对齐显示器（CEF 默认 30，见 windowlessFrameRate）：浏览器在组合时创建、全应用只有一个实例，
    // 等它出现设一次即可。放在 snapshotFlow 里而不是直接读：首次组合时它还是 null。
    LaunchedEffect(webViewState) {
        snapshotFlow { webViewState.nativeWebView }.filterNotNull().first()
            ?.setWindowlessFrameRate(windowlessFrameRate(displayRefreshRate()))
    }
    var laidOut by remember(transparent) { mutableStateOf(false) }
    // 外壳的比例尺（1dp = 多少设备像素）：装载完成后与页面的 devicePixelRatio 对账（见 HtmlWebEvent.Scale）
    val density = LocalDensity.current

    // 装载调度（对位 mac GraphWebView.updateNSView 的 Coordinator 去重）：
    // 源变更 → navigator 装载；同源仅 token 变 → reload()（垫了脚本的页面要重读、重落副本）
    val currentOnEvent by rememberUpdatedState(onEvent)
    val currentKey = remember(source, reloadToken, headScript) {
        source?.let { WebLoadKey(it, reloadToken, headScript) }
    }
    val lastLoad = remember(transparent) { mutableStateOf<WebLoadKey?>(null) }
    var activeLoad by remember(transparent) { mutableStateOf<WebLoadKey?>(null) }
    var completedLoad by remember(transparent) { mutableStateOf<WebLoadKey?>(null) }
    var seenLoading by remember(transparent) { mutableStateOf(false) }
    var stateAtLoad by remember(transparent) { mutableStateOf<LoadingState?>(null) }
    LaunchedEffect(laidOut, currentKey) {
        if (!laidOut) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        val key = currentKey
        if (key == null) {
            activeLoad = null; completedLoad = null; seenLoading = false; stateAtLoad = null; lastLoad.value = null
            return@LaunchedEffect
        }
        val last = lastLoad.value
        if (last == key) return@LaunchedEffect
        // 先失效旧完成事件，再发起新请求；库可能在我们读取 loadingState 前就复用旧 Finished。
        stateAtLoad = webViewState.loadingState
        activeLoad = key
        completedLoad = null
        seenLoading = false
        when {
            last == null -> navigator.load(key.source, key.headScript)
            last.source != key.source -> navigator.load(key.source, key.headScript)
            last.token != key.token && key.headScript == null && last.headScript == null -> navigator.reload()
            else -> navigator.load(key.source, key.headScript)
        }
        lastLoad.value = key
    }

    // 加载完成 → 事件（主帧错误如实报 Failed；否则 Loaded 带 JS 句柄）
    LaunchedEffect(webViewState, currentKey) {
        snapshotFlow { webViewState.loadingState }.collect { ls ->
            if (currentKey == null || activeLoad != currentKey) return@collect
            when (ls) {
                is LoadingState.Loading -> if (ls != stateAtLoad) seenLoading = true
                is LoadingState.Finished -> if (seenLoading) {
                    seenLoading = false
                    completedLoad = currentKey
                    val mainErr = webViewState.errorsForCurrentRequest.firstOrNull { it.isFromMainFrame }
                    if (mainErr != null) {
                        currentOnEvent?.invoke(HtmlWebEvent.Failed(L10n.t("cmp.webview.loadFailed", mainErr.description, mainErr.code)))
                    } else {
                        currentOnEvent?.invoke(
                            HtmlWebEvent.Loaded { script, onResult -> navigator.evaluateJavaScript(script, onResult) },
                        )
                        // 缩放核对：装载完成后读页面的 devicePixelRatio，与外壳的 density 对账（顺带记一行 stdout 便于排查）
                        navigator.evaluateJavaScript("window.devicePixelRatio") { raw ->
                            val pageScale = raw?.trim()?.trim('"')?.toFloatOrNull()
                            println("WEBVIEW_SCALE density=${density.density} fontScale=${density.fontScale} pageDpr=$raw")
                            if (pageScale != null && pageScale > 0f) {
                                currentOnEvent?.invoke(HtmlWebEvent.Scale(density.density, pageScale))
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    // 看门狗：15s 没等到当前请求完成 → 如实回退（含 browser 静默缺席或未观察到 Loading 的情形）
    LaunchedEffect(currentKey) {
        val key = currentKey ?: return@LaunchedEffect
        delay(15_000)
        if (activeLoad == key && completedLoad != key) {
            currentOnEvent?.invoke(HtmlWebEvent.Failed(L10n.t("cmp.webview.webviewTimeout")))
        }
    }

    // 场景内叠加层（命令面板 / 偏好 / 模态遮罩）打开期间：WebView 的 AWT 组件永远画在 Compose 场景之上，
    // 叠加层压到它的矩形就被盖住——藏起组件，原位画它被藏前的静帧（机理与取舍见 SceneOverlays）。
    val covered = SceneOverlays.covered
    val window = LocalAwtWindow.current
    var still by remember { mutableStateOf<ImageBitmap?>(null) }
    DisposableEffect(covered, window) {
        // 静帧要在挪走之前取：WebView 的组件是 GLCanvas，paint 出来是空图，取色走屏幕（见 captureStill）
        val components = findComponents(window) { isWebViewComponent(it) }
        if (covered && components.isNotEmpty()) {
            still = components.firstOrNull { it.width > 0 && it.height > 0 }?.let(::captureStill)?.toComposeImageBitmap()
        }
        onDispose { still = null }
    }
    Box(modifier) {
        WebView(
            state = webViewState,
            navigator = navigator,
            modifier = Modifier
                .matchParentSize()
                // 让位 = 把互操作节点整个挪到屏幕外。Compose 在渲染时会把互操作组件的矩形从场景里挖空（下面是
                // 重量级的原生窗口，挖空省得白画），所以藏它的 AWT 组件、改不透明、让父容器重画都没用：
                // 挖空的那块露出的是更底下的 Swing 面板底色（真窗口逐个试过，三次都是同一块 31,35,38）。
                // 挪走之后挖空的位置在屏幕外，场景里的静帧和遮罩就画得出来了；回来时原样放回，
                // 浏览器不重建、不重载，缩放平移都在（只是平移，不是改尺寸）。
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) {
                        if (covered) placeable.place(-PARK_OFFSCREEN, 0) else placeable.place(0, 0)
                    }
                }
                .onSizeChanged {
                    if (it.width > 0 && it.height > 0 && !laidOut) {
                        laidOut = true
                        NavTrace.mark("webview-laid-out")
                    }
                },
        )
        val frame = still
        if (covered && frame != null) {
            Image(
                bitmap = frame,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.FillBounds,
            )
        }
    }
}
