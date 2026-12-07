package canopy.engine

import canopy.ui.L10n
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// EngineLocator.kt —— 引擎发现与探活 + 引擎子进程执行。
// 发现顺序与各端一致：CAMBIUM_BIN → MOONGIT_BIN / DEEPGIT_BIN（旧名兜底）→ 仓内构建（../../cambium 等）→ PATH。
// 探活：`<引擎> version`，退出码 0 即就绪。所有引擎访问都是子进程 + --json，
// 没有 HTTP、没有 FFI、没有第二份事实来源（与 macos / deepin / linux 同一口径）。
//
// 【执行纪律】
//   · stdout / stderr 各用一条泵线程读：主线程先 waitFor(超时) 再收线程。
//     原来是「readText() 阻塞到 EOF 之后才 waitFor」——引擎挂死就永不超时，busy 永不复位；
//     stderr 从不读，写满管道后引擎自己也会卡住。
//   · stderr 必须带回来：引擎把很多失败原因只写在 stderr（如「✗ 未找到项目」），stdout 是空的。
//   · 运行中的进程按命令登记；「停止更新」只终止 update/deep 两类（mac terminateRunning(onlyCommands:) 对位）。

data class EngineProbe(
    val found: Boolean,
    val path: String,
    val version: String,
)

object EngineLocator {

    fun candidates(): List<String> {
        val home = File(System.getProperty("user.home"))
        // 显式覆盖（环境变量）永远第一：调试、CI、想换一份引擎的人都该能压过一切。
        val explicit = buildList {
            System.getenv("CAMBIUM_BIN")?.takeIf { it.isNotBlank() }?.let(::add)
            // 品牌升级（moongit → cambium）：用户 shell 里 export 过的旧变量名照样认，一个版本内不断
            System.getenv("MOONGIT_BIN")?.takeIf { it.isNotBlank() }?.let(::add)
            System.getenv("DEEPGIT_BIN")?.takeIf { it.isNotBlank() }?.let(::add)
        }
        val bundled = completeBundles(bundledEngineCandidates(home))
        // 仓内构建（engine 仓库与客户端仓库同层时）。目录名新旧都试：克隆下来的目录可能还叫旧名
        val repoBuilds = buildList {
            File("..").absoluteFile.parentFile?.let { repoParent ->
                listOf("cambium", "moongit", "moonGit").forEach { name ->
                    val p = File(repoParent, "$name/target/release/bin/main").absolutePath
                    if (File(p).canExecute()) add(p)
                }
            }
        }
        // APPDIR 由 jpackage 启动器设置 ⇒ 打包态。此时应用自带的引擎包必须排在 PATH
        // 与仓内构建之前：桌面会话 PATH 里可能是用户早先装的老引擎（没有 OCR sidecar），
        // 让 PATH 抢先 = 客户端自带的完整能力被旧引擎顶掉，`dendro delegate` 直接不可用。
        val packaged = !System.getenv("APPDIR").isNullOrBlank()
        return candidateOrder(
            explicit = explicit,
            bundled = bundled,
            repoBuilds = repoBuilds,
            pathNames = listOf("cambium", "moongit", "deepgit"),
            homeLauncher = File(home, ".local/bin/cambium").absolutePath,
            packaged = packaged,
        )
    }

    /**
     * 候选顺序（纯函数，判据 EngineLocatorCandidatesTest 直接钉）：
     * 显式覆盖 →（打包态）捆绑引擎 → 仓内构建 → PATH 名 →（开发态）捆绑引擎 → ~/.local/bin/cambium。
     * 开发态把捆绑位置放在 PATH 之后，避免 `gradle run` 调试的是本机旧安装而不是刚构建的引擎。
     */
    internal fun candidateOrder(
        explicit: List<String>,
        bundled: List<String>,
        repoBuilds: List<String>,
        pathNames: List<String>,
        homeLauncher: String,
        packaged: Boolean,
    ): List<String> = buildList {
        addAll(explicit)
        if (packaged) addAll(bundled)
        addAll(repoBuilds)
        addAll(pathNames)
        if (!packaged) addAll(bundled)
        add(homeLauncher)
    }

    /** 应用镜像/安装目录里的捆绑引擎启动器（未过滤完整性；不存在的也列出）。 */
    internal fun bundledEngineCandidates(home: File): List<File> = listOfNotNull(
        System.getenv("APPDIR")?.takeIf { it.isNotBlank() }?.let { File(it, "engine/bin/cambium-engine") },
        File(File(home, ".local/opt/canopy"), "engine/bin/cambium-engine"),
        File("/opt/canopy/engine/bin/cambium-engine"),
    )

    /**
     * 候选里只留下完整可用的捆绑引擎（纯函数，判据直接钉「过滤」这一步）。
     * 单个 isCompleteEngineBundle 判定对了、调用点忘了过滤，半残包照样会被排进候选——
     * 所以把过滤单独开出来，让负控能把它摘掉看红。
     */
    internal fun completeBundles(candidates: List<File>): List<String> =
        candidates.filter(::isCompleteEngineBundle).map { it.absolutePath }

    /**
     * 捆绑引擎包是否完整：启动器 + 真实二进制 + OCR sidecar 都可执行。
     *
     * 为什么必须查 sidecar：发行包缺 OCR sidecar 时 `dendro delegate` 必然报错。
     * 这类半残包（本机 2026-12-07 的用户级安装就是一例）如果被当成可用引擎，
     * 客户端会显示「已找到引擎」、却在委托能力上失败；不如跳过它继续找下一份，
     * 都找不到就如实报「引擎不可达」。sidecar 的四个名字与引擎自身的同目录探测
     * （opencodereview / .opencodereview / *.exe）保持一致，免得两边口径打架。
     */
    fun isCompleteEngineBundle(launcher: File): Boolean {
        if (!launcher.isFile || !launcher.canExecute()) return false
        val engineDir = launcher.parentFile?.parentFile ?: return false
        if (!File(engineDir, "cambium.bin").canExecute()) return false
        return SIDECAR_NAMES.any { File(engineDir, it).canExecute() }
    }

    private val SIDECAR_NAMES = listOf(
        "opencodereview", ".opencodereview", "opencodereview.exe", ".opencodereview.exe",
    )

    /** 判据入口（EngineLocatorCandidatesTest）：resolve 是私有的，这里只开一个只读窥视。 */
    fun forTestResolve(bin: String): String? = resolve(bin)?.absolutePath

    private fun resolve(bin: String): File? {
        if (bin.contains('/')) {
            val f = File(bin)
            return if (f.canExecute()) f.absoluteFile else null
        }
        val pathDirs = System.getenv("PATH")?.split(':') ?: emptyList()
        for (dir in pathDirs) {
            val f = File(dir, bin)
            if (f.canExecute()) return f.absoluteFile
        }
        return null
    }

    // ── 运行中进程登记（mac stopUpdate 等价物）──

    private val running = ConcurrentHashMap<Process, String>() // 进程 → 首参数（命令）

    /** 用户每按一次「停止更新」加一；期间结束的更新进程按「已停止」而不是「失败」回报。 */
    @Volatile
    private var stopSerial = 0

    /** 主动停止的回执码（调用方据此报「已停止」，不报「引擎退出码」）。 */
    const val STOPPED_RC = -2

    /** 更新类命令（mac terminateRunning(onlyCommands: ["update", "deep"]) 同款）。 */
    fun isUpdateCommand(command: String?): Boolean = command == "update" || command == "deep"

    /** 正在跑的更新进程数（>0 才允许「停止更新」）。 */
    fun runningUpdateCount(): Int = running.values.count { isUpdateCommand(it) }

    /**
     * 终止所有在跑的更新进程：先 SIGTERM 给引擎收尾窗口（写完回执、清临时文件），
     * 宽限 2 秒仍存活再强杀。只动 update/deep，不碰其它引擎进程。返回终止的进程数。
     * （会阻塞至多 2 秒——不要在界面线程上调，AppModel.stopUpdate 已放到协程里。）
     */
    fun terminateUpdates(): Int {
        val targets = running.filterValues { isUpdateCommand(it) }.keys.toList()
        stopSerial += 1
        targets.forEach { runCatching { it.destroy() } }
        val deadline = System.currentTimeMillis() + 2_000
        for (p in targets) {
            while (System.currentTimeMillis() < deadline && p.isAlive) {
                Thread.sleep(50)
            }
            if (p.isAlive) runCatching { p.destroyForcibly() }
        }
        return targets.size
    }

    // ── 执行核心 ──

    private class Exec(val rc: Int, val out: String, val err: String, val stopped: Boolean, val timedOut: Boolean)

    private fun pump(stream: InputStream, sb: StringBuilder): Thread =
        Thread {
            // 显式 UTF-8：引擎输出是 UTF-8，非 UTF-8 locale 下不能靠平台默认字符集
            runCatching { stream.bufferedReader(Charsets.UTF_8).use { sb.append(it.readText()) } }
        }.apply { isDaemon = true; name = "cambium-pipe"; start() }

    private fun exec(bin: String, args: List<String>, timeoutSec: Long, mergeErr: Boolean, noColor: Boolean): Exec {
        val command = args.firstOrNull() ?: ""
        val proc = ProcessBuilder(listOf(bin) + args)
            .redirectErrorStream(mergeErr)
            .apply { if (noColor) environment()["NO_COLOR"] = "1" }
            .start()
        running[proc] = command
        val serial = stopSerial
        try {
            val out = StringBuilder()
            val err = StringBuilder()
            val pumps = listOfNotNull(pump(proc.inputStream, out), if (mergeErr) null else pump(proc.errorStream, err))
            val finished = proc.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                // 超时：强杀后立刻返回，不等泵线程——被杀进程的子进程可能还攥着管道，
                // 等它们到 EOF 会把「1 秒超时」拖成好几秒。超时的输出本来也不要。
                proc.destroyForcibly()
                return Exec(-1, "", "", stopped = false, timedOut = true)
            }
            // 引擎退出后管道即到 EOF；给泵线程最多 2 秒收尾（子进程若还攥着管道也不卡死在这里）
            pumps.forEach { it.join(2_000) }
            val stopped = isUpdateCommand(command) && stopSerial != serial
            return Exec(proc.exitValue(), out.toString(), err.toString(), stopped, timedOut = false)
        } finally {
            running.remove(proc)
        }
    }

    /**
     * 同步执行引擎命令：**只回 stdout**（stderr 照读但丢弃——为了不堵管道）。
     * ⚠️ 不能把 stderr 并进来：引擎会在 stderr 打「命令将迁移」之类的提示，
     *    并进 stdout 后 `--json` 的输出就不干净了。要失败原因用 runSplit；要合并文本用 runMerged。
     * 超时返回 (-1, 原因)。
     */
    fun run(bin: String, args: List<String>, timeoutSec: Long = 120): Pair<Int, String> {
        val e = exec(bin, args, timeoutSec, mergeErr = false, noColor = false)
        return when {
            e.stopped -> Pair(STOPPED_RC, "")
            e.timedOut -> Pair(-1, L10n.t("cmp.err.timeoutSec", timeoutSec))
            else -> Pair(e.rc, e.out)
        }
    }

    /** 文本回执命令（render 系）：stderr **并入** stdout；NO_COLOR 双保险。 */
    fun runMerged(bin: String, args: List<String>, timeoutSec: Long = 120): Pair<Int, String> {
        val e = exec(bin, args, timeoutSec, mergeErr = true, noColor = true)
        return when {
            e.stopped -> Pair(STOPPED_RC, "")
            e.timedOut -> Pair(-1, L10n.t("cmp.err.timeoutSec", timeoutSec))
            else -> Pair(e.rc, e.out)
        }
    }

    /** stdout/stderr 分流：stdout 是纯净产物（引擎 JSON 调用一律走这条），失败原因在 stderr 里单独带回。 */
    fun runSplit(bin: String, args: List<String>, timeoutSec: Long = 120): Triple<Int, String, String> {
        val e = exec(bin, args, timeoutSec, mergeErr = false, noColor = true)
        return when {
            e.stopped -> Triple(STOPPED_RC, "", "")
            e.timedOut -> Triple(-1, "", L10n.t("cmp.err.timeoutSec", timeoutSec))
            else -> Triple(e.rc, e.out, e.err)
        }
    }

    suspend fun probe(): EngineProbe = withContext(Dispatchers.IO) {
        for (bin in candidates()) {
            val resolved = resolve(bin) ?: continue
            val (rc, out) = run(resolved.absolutePath, listOf("version"), timeoutSec = 30)
            if (rc == 0) {
                return@withContext EngineProbe(true, resolved.absolutePath, out.trim().lineSequence().firstOrNull() ?: "cambium")
            }
        }
        EngineProbe(false, "", "")
    }
}
