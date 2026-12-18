// AcpAgent.kt —— ACP（Agent Client Protocol）注册表驱动的 Agent 探测、单列表模型与权限策略。
//
// 【协议与注册表】https://agentclientprotocol.com/get-started/registry
// 资源 `acp-registry.json` 是官方索引 v1.0.0 快照（46 个 Agent，binary / npx / uvx 分发）。
// 探测以注册表为准：
//   · 按当前平台解析 binary 的 cmd/args；
//   · 查找本机 npm 全局安装与 `~/.npm/_npx` 缓存里的 npx 包（读 package.json 的 bin，不联网安装）；
//   · 查找已安装 CLI 的别名入口（qodercli、mcode、cursor-agent 等）与少量注册表外本地 ACP CLI（Command Code）；
//   · 对候选真实执行 initialize → session/new 握手，区分 READY / NEEDS_AUTH / UNAVAILABLE（带 stderr/错误原因）。
// 不自动安装/下载软件包；未安装的注册表条目只在「ACP 注册表」目录里展示安装方式。
// 【单列表】首项永远是内置默认 Canopy Agent（不写框架名）；其余条目只来自真实握手通过的 ACP 探测。
// 【权限纪律】默认只读：写入/命令权限请求一律拒绝（无 reject 选项宁可取消）；「每次询问」经
// AcpPermissionCenter 交给界面确认；只有用户显式选「允许写操作」才自动批准。客户端不传 API Key。

package canopy.agent

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.min

const val ACP_REGISTRY_URL = "https://agentclientprotocol.com/get-started/registry"
const val BUILTIN_AGENT_ID = "builtin"

enum class AcpStatus { READY, NEEDS_AUTH, UNAVAILABLE }

enum class AcpPermissionMode(val wire: String) {
    READ_ONLY("read_only"),
    ASK("ask"),
    ALLOW_WRITES("allow_writes");

    companion object {
        fun fromWire(value: String?): AcpPermissionMode =
            entries.firstOrNull { it.wire == value?.trim() } ?: READ_ONLY
    }
}

data class AcpPermissionOption(
    val optionId: String,
    val name: String,
    val kind: String,
)

/** 一个待确认的 ACP 权限请求（界面从 AcpPermissionCenter.pending 读）。 */
data class PendingPermission(
    val agentId: String,
    val agentName: String,
    val sessionId: String,
    val toolTitle: String,
    val toolKind: String,
    val options: List<AcpPermissionOption>,
) {
    fun allowOption(): AcpPermissionOption? = options.firstOrNull { it.kind == "allow_once" }
        ?: options.firstOrNull { it.kind == "allow_always" }
    fun rejectOption(): AcpPermissionOption? = options.firstOrNull { it.kind == "reject_once" }
        ?: options.firstOrNull { it.kind == "reject_always" }
}

/**
 * 权限请求的唯一中转：ACP 后端线程等在这里，界面按钮通过 respond 放行或拒绝。
 * 一次只保留一个 pending（同一后端按任务串行运行）；新请求会以取消结束旧等待，避免悬挂。
 */
object AcpPermissionCenter {
    private val lock = Any()
    private val _pending = MutableStateFlow<PendingPermission?>(null)
    val pending: StateFlow<PendingPermission?> = _pending.asStateFlow()
    private var waiter: CompletableFuture<String?>? = null

    fun awaitDecision(request: PendingPermission): String? {
        val future = CompletableFuture<String?>()
        synchronized(lock) {
            waiter?.complete(null)
            waiter = future
            _pending.value = request
        }
        return try {
            future.get()
        } catch (_: Exception) {
            null
        } finally {
            synchronized(lock) {
                if (waiter === future) {
                    waiter = null
                    _pending.value = null
                }
            }
        }
    }

    fun respond(optionId: String?) {
        synchronized(lock) {
            val w = waiter
            waiter = null
            _pending.value = null
            w?.complete(optionId)
        }
    }

    /** 取消等待（停止任务 / 关闭窗口时调用）。 */
    fun cancelPending() = respond(null)
}

// ══════════════════ 官方 ACP 注册表（资源快照 v1.0.0）══════════════════

data class AcpBinaryDist(
    val archive: String,
    val cmd: String,
    val args: List<String>,
    val env: Map<String, String>,
)

data class AcpPackageDist(
    val packageSpec: String,
    val packageName: String,
    val version: String,
    val args: List<String>,
    val env: Map<String, String>,
)

data class AcpRegistryAgent(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val repository: String,
    val website: String,
    val license: String,
    val binary: Map<String, AcpBinaryDist>,
    val npx: AcpPackageDist?,
    val uvx: AcpPackageDist?,
)

data class AcpRegistry(
    val version: String,
    val agents: List<AcpRegistryAgent>,
) {
    fun byId(id: String): AcpRegistryAgent? = agents.firstOrNull { it.id == id }

    companion object {
        const val RESOURCE = "/acp-registry.json"

        fun parse(text: String): AcpRegistry {
            val root = Json.parseToJsonElement(text).jsonObject
            val version = jsonStr(root, "version").orEmpty()
            val agents = (root["agents"] as? JsonArray).orEmpty().mapNotNull { el ->
                parseAgent(el as? JsonObject ?: return@mapNotNull null)
            }
            return AcpRegistry(version, agents)
        }

        private val cached: AcpRegistry by lazy { loadRaw() }

        private fun loadRaw(): AcpRegistry {
            val text = AcpRegistry::class.java.getResourceAsStream(RESOURCE)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: return AcpRegistry("", emptyList())
            return runCatching { parse(text) }.getOrElse { AcpRegistry("", emptyList()) }
        }

        fun load(): AcpRegistry = cached

        private fun parseAgent(o: JsonObject): AcpRegistryAgent? {
            val id = jsonStr(o, "id") ?: return null
            val dist = o["distribution"] as? JsonObject
            val binary = linkedMapOf<String, AcpBinaryDist>()
            (dist?.get("binary") as? JsonObject)?.forEach { (platform, el) ->
                val b = el as? JsonObject ?: return@forEach
                binary[platform] = AcpBinaryDist(
                    archive = jsonStr(b, "archive").orEmpty(),
                    cmd = jsonStr(b, "cmd").orEmpty(),
                    args = jsonStringList(b["args"]),
                    env = jsonStringMap(b["env"]),
                )
            }
            return AcpRegistryAgent(
                id = id,
                name = jsonStr(o, "name") ?: id,
                version = jsonStr(o, "version").orEmpty(),
                description = jsonStr(o, "description").orEmpty(),
                repository = jsonStr(o, "repository").orEmpty(),
                website = jsonStr(o, "website").orEmpty(),
                license = jsonStr(o, "license").orEmpty(),
                binary = binary,
                npx = parsePackageDist(dist?.get("npx") as? JsonObject),
                uvx = parsePackageDist(dist?.get("uvx") as? JsonObject),
            )
        }

        private fun parsePackageDist(o: JsonObject?): AcpPackageDist? {
            if (o == null) return null
            val raw = jsonStr(o, "package") ?: return null
            val (name, version) = splitPackageSpec(raw)
            return AcpPackageDist(
                packageSpec = raw,
                packageName = name,
                version = version,
                args = jsonStringList(o["args"]),
                env = jsonStringMap(o["env"]),
            )
        }

        /** `@scope/pkg@1.2.3` / `pkg@1.2.3` / `pkg==1.2.3` → (name, version)。 */
        internal fun splitPackageSpec(raw: String): Pair<String, String> {
            val s = raw.trim()
            val eq = s.indexOf("==")
            if (eq > 0) return s.substring(0, eq).trim() to s.substring(eq + 2).trim()
            val at = s.lastIndexOf('@')
            if (at > 0) return s.substring(0, at).trim() to s.substring(at + 1).trim()
            return s to ""
        }

        private fun jsonStr(o: JsonObject?, key: String): String? =
            (o?.get(key) as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
    }
}

/** 当前系统可能对应的注册表 binary platform key（按优先级）。 */
fun hostPlatformKeys(
    osName: String = System.getProperty("os.name").orEmpty(),
    osArch: String = System.getProperty("os.arch").orEmpty(),
): List<String> {
    val os = when {
        osName.contains("win", ignoreCase = true) -> "windows"
        osName.contains("mac", ignoreCase = true) || osName.contains("darwin", ignoreCase = true) -> "darwin"
        else -> "linux"
    }
    val arch = if (osArch.lowercase().let { it.contains("aarch64") || it.contains("arm64") }) "aarch64" else "x86_64"
    return if (os == "linux") listOf("linux-$arch", "linux-$arch-musl") else listOf("$os-$arch")
}

/** 注册表条目的安装/启动方式（目录与未安装提示用）。 */
fun AcpRegistryAgent.installHints(platformKeys: List<String> = hostPlatformKeys()): List<String> = buildList {
    npx?.let { add("npx -y ${it.packageSpec} ${it.args.joinToString(" ")}".trim()) }
    uvx?.let { add("uvx ${it.packageSpec} ${it.args.joinToString(" ")}".trim()) }
    val key = platformKeys.firstOrNull { it in binary }
    if (key != null) add("binary ($key): ${binary.getValue(key).cmd.removePrefix("./")}")
}

private fun jsonStringList(el: JsonElement?): List<String> =
    (el as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()

private fun jsonStringMap(el: JsonElement?): Map<String, String> {
    val o = el as? JsonObject ?: return emptyMap()
    return o.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.let { k to it } }.toMap()
}

// ══════════════════ 本地候选解析（PATH / npm 全局 / npx 缓存 / 别名）══════════════════

data class AcpAgentSpec(
    val id: String,
    val displayName: String,
    val description: String,
    val commands: List<String>,
    val args: List<String>,
    val installHint: String,
    /** 分发包要求的环境变量（如 AUGMENT_DISABLE_AUTO_UPDATE=1）。 */
    val extraEnv: Map<String, String> = emptyMap(),
    val registryId: String? = null,
)

/** 注册表里没有、但本机 CLI 明确支持 ACP 的补充适配器（以真实握手为准）。 */
val LOCAL_ACP_SUPPLEMENTAL_SPECS: List<AcpAgentSpec> = listOf(
    AcpAgentSpec(
        id = "command-code",
        displayName = "Command Code",
        description = "Command Code CLI over ACP (stdio)",
        commands = listOf("command-code", "commandcode", "cmd", "cmdc"),
        args = listOf("acp"),
        installHint = "npm install -g command-code",
    ),
)

/** 注册表 npx 包 / id 对应的本机命令别名（含旧适配器名）。 */
private val EXTRA_COMMANDS_BY_REGISTRY_ID: Map<String, List<String>> = mapOf(
    "claude-acp" to listOf("claude-agent-acp", "claude-code-acp"),
    "codex-acp" to listOf("codex-acp"),
    "qoder" to listOf("qodercli", "qoder"),
    "minimax-code" to listOf("mcode"),
    "cursor" to listOf("cursor-agent"),
    "qwen-code" to listOf("qwen", "qwen-code"),
    "github-copilot-cli" to listOf("copilot"),
    "kimi-code" to listOf("kimi"),
    "grok-build" to listOf("grok"),
)

/** 注册表规范 npx 包未安装时，可回退的本地缓存适配器包（旧包名，不带 @version）。 */
private val FALLBACK_NPM_PACKAGES_BY_REGISTRY_ID: Map<String, List<String>> = mapOf(
    "claude-acp" to listOf("@zed-industries/claude-code-acp"),
    "codex-acp" to listOf("@zed-industries/codex-acp"),
)

private val PACKAGE_COMMAND_HINTS: Map<String, List<String>> = mapOf(
    "@qoder-ai/qodercli" to listOf("qodercli"),
    "@minimax-ai/code-acp" to listOf("mcode"),
    "@google/gemini-cli" to listOf("gemini"),
    "@qwen-code/qwen-code" to listOf("qwen"),
    "@github/copilot" to listOf("copilot"),
    "@agentclientprotocol/claude-agent-acp" to listOf("claude-agent-acp"),
    "@zed-industries/claude-code-acp" to listOf("claude-code-acp"),
    "@agentclientprotocol/codex-acp" to listOf("codex-acp"),
    "@zed-industries/codex-acp" to listOf("codex-acp"),
    "cline" to listOf("cline"),
    "pi-acp" to listOf("pi-acp"),
    "@moonshot-ai/kimi-code" to listOf("kimi"),
    "@xai-official/grok" to listOf("grok"),
)

/** 一个已在本机找到启动入口的候选（尚未握手）。 */
data class AcpLaunchCandidate(
    val spec: AcpAgentSpec,
    val executable: File,
    val source: String,
    val installedVersion: String? = null,
    val registryVersion: String? = null,
    val registryAgent: AcpRegistryAgent? = null,
) {
    val registryId: String? get() = registryAgent?.id
}

/** 兼容旧调用点 / 旧判据的静态 spec 列表（从注册表派生，不再用于探测）。 */
val ACP_AGENT_SPECS: List<AcpAgentSpec> by lazy {
    val reg = AcpRegistry.load()
    reg.agents.mapNotNull { a ->
        val keys = hostPlatformKeys()
        val bin = keys.firstNotNullOfOrNull { a.binary[it] }
        val npx = a.npx
        val args = npx?.args ?: bin?.args ?: emptyList()
        val env = npx?.env ?: bin?.env ?: emptyMap()
        val cmds = buildList {
            bin?.cmd?.let { add(baseCommandName(it)) }
            addAll(EXTRA_COMMANDS_BY_REGISTRY_ID[a.id].orEmpty())
            npx?.let { addAll(PACKAGE_COMMAND_HINTS[it.packageName].orEmpty()) }
        }.distinct()
        AcpAgentSpec(
            id = a.id, displayName = a.name, description = a.description,
            commands = cmds, args = args,
            installHint = a.installHints(keys).firstOrNull().orEmpty(),
            extraEnv = env, registryId = a.id,
        )
    }
}

private fun baseCommandName(cmd: String): String = cmd.trim().removePrefix("./").split('/').last()

internal fun candidateDirs(env: Map<String, String>, home: File, extra: List<File>): List<File> {
    val dirs = buildList {
        env["PATH"].orEmpty().split(File.pathSeparator).filter { it.isNotBlank() }.forEach { add(File(it)) }
        add(File(home, ".local/bin"))
        add(File(home, ".npm-global/bin"))
        add(File(home, ".volta/bin"))
        add(File(home, ".bun/bin"))
        extra.forEach { add(it) }
    }
    return dirs.distinctBy { it.absolutePath }
}

private fun executableNames(name: String): List<String> {
    val win = System.getProperty("os.name").orEmpty().lowercase().contains("win")
    return if (win) listOf("$name.cmd", "$name.exe", "$name.bat", name) else listOf(name)
}

internal fun findExecutableByName(name: String, dirs: List<File>): File? =
    dirs.asSequence().flatMap { d -> executableNames(name).asSequence().map { File(d, it) } }
        .firstOrNull { it.isFile && it.canExecute() }

fun findAcpExecutable(
    spec: AcpAgentSpec,
    env: Map<String, String> = System.getenv(),
    home: File = File(System.getProperty("user.home")),
    extraPaths: List<File> = emptyList(),
): File? = findExecutable(spec.commands, env, home, extraPaths)

private fun findExecutable(names: List<String>, env: Map<String, String>, home: File, extraPaths: List<File>): File? {
    val dirs = candidateDirs(env, home, extraPaths)
    return names.asSequence().mapNotNull { findExecutableByName(it, dirs) }.firstOrNull()
}

private fun nodeModulesRoots(env: Map<String, String>, home: File, extraPaths: List<File>): List<File> {
    val roots = linkedSetOf<File>()
    val pathDirs = env["PATH"].orEmpty().split(File.pathSeparator).filter { it.isNotBlank() }.map(::File)
    (pathDirs + extraPaths).forEach { dir ->
        val parent = dir.parentFile
        if (parent != null) {
            val lib = File(parent, "lib/node_modules")
            if (lib.isDirectory) roots += lib
            val direct = File(parent, "node_modules")
            if (direct.isDirectory) roots += direct
        }
    }
    listOf(
        File(home, ".npm-global/lib/node_modules"),
        File(home, ".local/lib/node_modules"),
        File("/usr/local/lib/node_modules"),
        File("/usr/lib/node_modules"),
    ).filter { it.isDirectory }.forEach { roots += it }
    // Node 装在 ~/.local/opt/node-* 或 nvm 等非常规路径时也看一眼。
    home.resolve(".local/opt").listFiles()?.filter { it.isDirectory && it.name.startsWith("node") }?.forEach { nodeDir ->
        listOf(File(nodeDir, "lib/node_modules"), File(nodeDir, "node_modules")).filter { it.isDirectory }.forEach { roots += it }
    }
    // npx 缓存：~/.npm/_npx/<hash>/node_modules
    home.resolve(".npm/_npx").listFiles()?.filter { it.isDirectory }?.forEach { cache ->
        val nm = File(cache, "node_modules")
        if (nm.isDirectory) roots += nm
    }
    return roots.toList()
}

private data class NpmPackageHit(
    val packageDir: File,
    val nodeModulesRoot: File,
    val version: String,
    val binPath: File,
)

private fun readJsonObject(file: File): JsonObject? =
    runCatching { Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject }.getOrNull()

private fun findNpmPackageOnDisk(
    packageName: String,
    env: Map<String, String>,
    home: File,
    extraPaths: List<File>,
    preferredBins: List<String>,
): NpmPackageHit? {
    for (root in nodeModulesRoots(env, home, extraPaths)) {
        val dir = File(root, packageName)
        val pj = File(dir, "package.json")
        if (!pj.isFile) continue
        val obj = readJsonObject(pj) ?: continue
        val version = jsonStrOrNull(obj, "version").orEmpty()
        val binEl = obj["bin"]
        val binMap: Map<String, String> = when (binEl) {
            is JsonPrimitive -> mapOf(baseCommandName(packageName) to binEl.content)
            is JsonObject -> binEl.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.let { k to it } }.toMap()
            else -> emptyMap()
        }
        if (binMap.isEmpty()) continue
        val keys = (preferredBins + binMap.keys).distinct()
        val prefixBins = buildList {
            add(File(root, ".bin"))
            root.parentFile?.let { add(File(it, "bin")) }
            root.parentFile?.parentFile?.let { add(File(it, "bin")) }
        }
        outer@ for (key in keys) {
            val rel = binMap[key] ?: continue
            for (dir2 in prefixBins) {
                for (name in executableNames(key)) {
                    val f = File(dir2, name)
                    if (f.isFile && f.canExecute()) return NpmPackageHit(dir, root, version, f)
                }
            }
            val target = File(dir, rel)
            if (target.isFile && target.canExecute()) return NpmPackageHit(dir, root, version, target)
            // .mjs/.js 的 bin 有时没可执行位：用同目录 node 启动不在这里猜，交给 npx 全局链接。
        }
    }
    return null
}

private fun jsonStrOrNull(o: JsonObject, key: String): String? = (o[key] as? JsonPrimitive)?.content

private fun commandsForRegistryAgent(agent: AcpRegistryAgent, bin: AcpBinaryDist?, npx: AcpPackageDist?, uvx: AcpPackageDist?): List<String> = buildList {
    bin?.cmd?.let { add(baseCommandName(it)) }
    addAll(EXTRA_COMMANDS_BY_REGISTRY_ID[agent.id].orEmpty())
    npx?.let { p ->
        addAll(PACKAGE_COMMAND_HINTS[p.packageName].orEmpty())
        val base = p.packageName.substringAfterLast('/')
        add(base)
        if (base.endsWith("-cli")) add(base.removeSuffix("-cli"))
    }
    uvx?.let { p ->
        addAll(PACKAGE_COMMAND_HINTS[p.packageName].orEmpty())
        add(p.packageName.substringAfterLast('/'))
    }
    add(agent.id)
}.distinct()

private fun registryCandidates(
    agent: AcpRegistryAgent,
    env: Map<String, String>,
    home: File,
    extraPaths: List<File>,
    platformKeys: List<String>,
): List<AcpLaunchCandidate> {
    val bin = platformKeys.firstNotNullOfOrNull { agent.binary[it] }
    val npx = agent.npx
    val uvx = agent.uvx
    val launchArgs = npx?.args ?: bin?.args ?: uvx?.args ?: emptyList()
    val launchEnv = npx?.env ?: bin?.env ?: uvx?.env ?: emptyMap()
    val commands = commandsForRegistryAgent(agent, bin, npx, uvx)
    val dirs = candidateDirs(env, home, extraPaths)
    val raw = ArrayList<AcpLaunchCandidate>()

    // 1) PATH 上的直接可执行（含注册表 binary cmd、别名命令如 qodercli / mcode / cursor-agent）。
    for (cmd in commands) {
        val exe = findExecutableByName(cmd, dirs) ?: continue
        // 若命中的是 binary 分发的原始命令，则使用 binary 的 args/env；别名则用 npx 分发的 args/env（或回退）。
        val isBinaryCmd = bin != null && cmd == baseCommandName(bin.cmd)
        val args = if (isBinaryCmd) bin?.args ?: launchArgs else launchArgs
        val envMap = if (isBinaryCmd) bin?.env ?: launchEnv else launchEnv
        raw += AcpLaunchCandidate(
            spec = AcpAgentSpec(
                id = agent.id, displayName = agent.name, description = agent.description,
                commands = listOf(cmd), args = args, installHint = agent.installHints(platformKeys).firstOrNull().orEmpty(),
                extraEnv = envMap, registryId = agent.id,
            ),
            executable = exe,
            source = "PATH",
            registryVersion = agent.version,
            registryAgent = agent,
        )
    }

    // 2) npm 全局 / npx 缓存里的分发包（读 package.json bin；不联网下载）。
    val packageSpecs = buildList {
        npx?.let { add(it to launchArgs) }
        FALLBACK_NPM_PACKAGES_BY_REGISTRY_ID[agent.id].orEmpty().forEach { pkg ->
            add(AcpPackageDist(pkg, pkg, "", npx?.args.orEmpty(), npx?.env.orEmpty()) to launchArgs)
        }
    }
    for ((dist, args) in packageSpecs) {
        val preferred = PACKAGE_COMMAND_HINTS[dist.packageName].orEmpty() +
            EXTRA_COMMANDS_BY_REGISTRY_ID[agent.id].orEmpty() +
            listOf(dist.packageName.substringAfterLast('/'))
        val hit = findNpmPackageOnDisk(dist.packageName, env, home, extraPaths, preferred) ?: continue
        val source = if (hit.nodeModulesRoot.absolutePath.contains("/_npx/")) "npx 缓存" else "npm 全局"
        raw += AcpLaunchCandidate(
            spec = AcpAgentSpec(
                id = agent.id, displayName = agent.name, description = agent.description,
                commands = listOf(hit.binPath.name), args = args, installHint = agent.installHints(platformKeys).firstOrNull().orEmpty(),
                extraEnv = dist.env, registryId = agent.id,
            ),
            executable = hit.binPath,
            source = source,
            installedVersion = hit.version,
            registryVersion = agent.version,
            registryAgent = agent,
        )
    }
    return raw.distinctBy { it.executable.canonicalPath }
}

private fun supplementalCandidates(
    spec: AcpAgentSpec,
    env: Map<String, String>,
    home: File,
    extraPaths: List<File>,
): List<AcpLaunchCandidate> {
    val dirs = candidateDirs(env, home, extraPaths)
    return spec.commands.asSequence().mapNotNull { cmd ->
        findExecutableByName(cmd, dirs)?.let { exe ->
            AcpLaunchCandidate(
                spec = spec.copy(commands = listOf(cmd)),
                executable = exe,
                source = "PATH",
            )
        }
    }.distinctBy { it.executable.canonicalPath }.toList()
}

/**
 * 解析一个选择 id 当前可用的启动入口（不握手）。供 UiAgentBackend 在任务启动时取真实可执行路径与
 * 注册表 args/env；找不到返回 null（调用方必须走可见的回退提示，不静默）。
 */
fun resolveAcpLaunch(
    id: String,
    env: Map<String, String> = System.getenv(),
    home: File = File(System.getProperty("user.home")),
    extraPaths: List<File> = emptyList(),
    registry: AcpRegistry = AcpRegistry.load(),
    platformKeys: List<String> = hostPlatformKeys(),
): AcpLaunchCandidate? {
    val regAgent = registry.byId(id)
    if (regAgent != null) return registryCandidates(regAgent, env, home, extraPaths, platformKeys).firstOrNull()
    val extra = LOCAL_ACP_SUPPLEMENTAL_SPECS.firstOrNull { it.id == id } ?: return null
    return supplementalCandidates(extra, env, home, extraPaths).firstOrNull()
}

// ══════════════════ 单列表模型 ══════════════════

data class AcpAgentInfo(
    val id: String,
    val displayName: String,
    val description: String,
    val executablePath: String?,
    val version: String,
    val status: AcpStatus,
    val detail: String,
    val authMethods: List<String> = emptyList(),
    val source: String = "",
    val launchArgs: List<String> = emptyList(),
    val launchEnv: Map<String, String> = emptyMap(),
    val installHint: String = "",
    val registryVersion: String? = null,
    val registryId: String? = null,
)

/** 单列表里的条目：内置默认永远排第一。 */
data class AgentRackEntry(
    val id: String,
    val name: String,
    val description: String,
    val builtin: Boolean,
    val status: AcpStatus?,
    val detail: String? = null,
    val version: String? = null,
    val executablePath: String? = null,
    val descriptionKey: String? = null,
    val authMethods: List<String> = emptyList(),
    val source: String = "",
    val registryVersion: String? = null,
    val installHint: String = "",
) {
    val selectable: Boolean get() = builtin || status == AcpStatus.READY
    val isDefault: Boolean get() = builtin
}

fun builtinAgentEntry(): AgentRackEntry = AgentRackEntry(
    id = BUILTIN_AGENT_ID,
    name = "Canopy Agent",
    description = "Built-in default agent",
    builtin = true,
    status = null,
    detail = null,
    descriptionKey = "cmp.d4.agent.builtinDesc",
)

/** 唯一 Agent 清单：内置默认在前，其后 ACP 检测结果按名称排序，丢弃重复 / 冒充内置的 id。 */
fun buildAgentRack(detected: List<AcpAgentInfo>): List<AgentRackEntry> {
    val builtin = builtinAgentEntry()
    val rest = detected
        .filter { it.id != BUILTIN_AGENT_ID && !it.id.startsWith("builtin") }
        .distinctBy { it.id }
        .sortedWith(compareBy<AcpAgentInfo> {
            when (it.status) {
                AcpStatus.READY -> 0
                AcpStatus.NEEDS_AUTH -> 1
                AcpStatus.UNAVAILABLE -> 2
            }
        }.thenBy { it.displayName.lowercase() })
        .map { info ->
            AgentRackEntry(
                id = info.id,
                name = info.displayName,
                description = info.description,
                builtin = false,
                status = info.status,
                detail = info.detail,
                version = info.version.takeIf { it.isNotBlank() },
                executablePath = info.executablePath,
                authMethods = info.authMethods,
                source = info.source,
                registryVersion = info.registryVersion,
                installHint = info.installHint,
            )
        }
    return listOf(builtin) + rest
}

fun resolveSelectedAgent(rack: List<AgentRackEntry>, savedId: String?): AgentRackEntry {
    val builtin = rack.firstOrNull { it.builtin } ?: builtinAgentEntry()
    if (savedId.isNullOrBlank()) return builtin
    return rack.firstOrNull { it.id == savedId && it.selectable } ?: builtin
}

/** 旧 SystemAgentDiscovery id → 注册表 id（仅名字不同，语义同一个 Agent）。 */
private val LEGACY_AGENT_ID_ALIASES: Map<String, String> = mapOf(
    "claude-code" to "claude-acp",
    "codex" to "codex-acp",
    "cursor-agent" to "cursor",
    "qwen" to "qwen-code",
)

/** 旧设置迁移到新单列表：只映射已检测到且就绪的 ACP id，其余落内置默认。 */
fun migrateLegacyAgentSelection(legacyBackend: String?, legacySystemId: String?, detectedIds: Set<String>): String {
    if (legacyBackend == "system" || legacyBackend == "auto") {
        val legacy = legacySystemId?.trim().orEmpty()
        val mapped = LEGACY_AGENT_ID_ALIASES[legacy] ?: legacy
        if (mapped.isNotBlank() && mapped in detectedIds && mapped != BUILTIN_AGENT_ID) return mapped
    }
    return BUILTIN_AGENT_ID
}

/** 权限策略选择：只读只挑 reject，允许写只挑 allow；ASK 由界面决定（返回 null）。 */
fun choosePermissionOption(options: List<AcpPermissionOption>, mode: AcpPermissionMode): String? = when (mode) {
    AcpPermissionMode.READ_ONLY -> (options.firstOrNull { it.kind == "reject_once" }
        ?: options.firstOrNull { it.kind == "reject_always" })?.optionId
    AcpPermissionMode.ALLOW_WRITES -> (options.firstOrNull { it.kind == "allow_once" }
        ?: options.firstOrNull { it.kind == "allow_always" })?.optionId
    AcpPermissionMode.ASK -> null
}

fun permissionKey(agentId: String): String = "agent.permission.$agentId"

// ══════════════════ 握手与探测 ══════════════════

data class AcpInitializeInfo(
    val name: String,
    val version: String,
    val authMethods: List<String>,
    val protocolVersion: Int?,
    val authNames: List<String> = emptyList(),
) {
    companion object {
        fun parse(result: JsonObject): AcpInitializeInfo {
            val agentInfo = result["agentInfo"] as? JsonObject
            val authObjs = (result["authMethods"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            val authIds = authObjs.mapNotNull { jsonStr(it, "id") ?: jsonStr(it, "name") }
            val authNames = authObjs.mapNotNull { jsonStr(it, "description") ?: jsonStr(it, "name") }
            val proto = (result["protocolVersion"] as? JsonPrimitive)?.content?.toIntOrNull()
            return AcpInitializeInfo(
                name = jsonStr(agentInfo, "name") ?: jsonStr(agentInfo, "title").orEmpty(),
                version = jsonStr(agentInfo, "version").orEmpty(),
                authMethods = authIds,
                protocolVersion = proto,
                authNames = authNames,
            )
        }
    }
}

/** session/new 的错误分类：认证未完成 → NEEDS_AUTH，其余 → UNAVAILABLE（绝不伪装成就绪）。 */
fun sessionErrorStatus(error: JsonElement?): Pair<AcpStatus, String> {
    val o = error as? JsonObject
    val code = (o?.get("code") as? JsonPrimitive)?.content?.toIntOrNull()
    val message = jsonStr(o, "message") ?: (error as? JsonPrimitive)?.content ?: "session/new 失败"
    val authLike = code == -32000 || message.contains("auth", ignoreCase = true) ||
        message.contains("login", ignoreCase = true) || message.contains("sign in", ignoreCase = true)
    return (if (authLike) AcpStatus.NEEDS_AUTH else AcpStatus.UNAVAILABLE) to message
}

private fun jsonStr(o: JsonObject?, key: String): String? =
    (o?.get(key) as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }

/** 握手结果组装（纯函数，判据见 AcpAgentTest）：缺 sessionId 不等于成功；需要登录时附上 authMethods 提示。 */
fun handshakeInfo(
    spec: AcpAgentSpec,
    executablePath: String,
    initialize: AcpInitializeInfo?,
    initializeError: String?,
    sessionResult: JsonObject?,
    sessionError: JsonElement?,
): AcpAgentInfo {
    if (initialize == null) {
        return AcpAgentInfo(
            spec.id, spec.displayName, spec.description, executablePath, "", AcpStatus.UNAVAILABLE,
            initializeError ?: "initialize 未返回结果",
            launchArgs = spec.args, launchEnv = spec.extraEnv, installHint = spec.installHint,
            registryId = spec.registryId,
        )
    }
    fun enrich(status: AcpStatus, detail: String): AcpAgentInfo = AcpAgentInfo(
        spec.id, spec.displayName, spec.description, executablePath,
        initialize.version, status, detail, initialize.authMethods,
        launchArgs = spec.args, launchEnv = spec.extraEnv, installHint = spec.installHint,
        registryId = spec.registryId,
    )
    if (sessionResult != null) {
        val sessionId = jsonStr(sessionResult, "sessionId")
        if (!sessionId.isNullOrBlank()) return enrich(AcpStatus.READY, "ACP 握手成功")
        val (status, detail) = sessionErrorStatus(sessionError ?: JsonObject(emptyMap()))
        val authHint = if (status == AcpStatus.NEEDS_AUTH) authHint(initialize, detail) else detail
        return enrich(status, if (detail.isBlank()) "session/new 未返回 sessionId" else authHint)
    }
    val (status, detail) = sessionErrorStatus(sessionError)
    return enrich(status, if (status == AcpStatus.NEEDS_AUTH) authHint(initialize, detail) else detail)
}

private fun authHint(init: AcpInitializeInfo, detail: String): String {
    val hint = init.authNames.firstOrNull() ?: init.authMethods.firstOrNull()
    return if (hint.isNullOrBlank() || detail.contains(hint)) detail else "$detail（$hint）"
}

/**
 * 真实握手：启动 → initialize → session/new → 立即清理。
 * 超时看门狗先杀后代再杀父进程；失败原因优先取 stderr（如 cline 缺平台二进制、pi 缺 pi 可执行）。
 */
fun probeAcpAgent(
    spec: AcpAgentSpec,
    executable: File,
    cwd: File = File(System.getProperty("user.home")),
    timeoutMs: Long = 6_000,
): AcpAgentInfo {
    val process: Process
    try {
        val pb = ProcessBuilder(listOf(executable.absolutePath) + spec.args).directory(cwd)
        if (spec.extraEnv.isNotEmpty()) pb.environment().putAll(spec.extraEnv)
        process = pb.start()
    } catch (e: Exception) {
        return AcpAgentInfo(spec.id, spec.displayName, spec.description, executable.absolutePath, "", AcpStatus.UNAVAILABLE, "无法启动：${e.message ?: e.javaClass.simpleName}")
    }
    val stderr = StringBuilder()
    var processExited = false
    val stderrThread = Thread {
        runCatching {
            process.errorStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val chunk = reader.readText().takeLast(2_000)
                synchronized(stderr) { stderr.append(chunk) }
            }
        }
    }.apply { isDaemon = true; start() }
    fun killTree() {
        runCatching { process.toHandle().descendants().toList().forEach { it.destroyForcibly() } }
        runCatching { process.destroyForcibly() }
    }
    val watchdog = Thread {
        runCatching {
            if (process.isAlive) {
                Thread.sleep(timeoutMs)
                if (process.isAlive) killTree()
            }
        }
    }.apply { isDaemon = true; start() }
    fun stderrText(): String {
        runCatching { stderrThread.join(200) }
        return synchronized(stderr) { stderr.toString().trim() }
    }
    fun cleanup() {
        processExited = true
        runCatching { process.outputStream.close() }
        killTree()
        runCatching { process.waitFor(300, TimeUnit.MILLISECONDS) }
        runCatching { stderrThread.join(250) }
        runCatching { watchdog.interrupt() }
    }
    try {
        val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
        val reader = process.inputStream.bufferedReader(Charsets.UTF_8)
        val nextId = java.util.concurrent.atomic.AtomicInteger(0)
        fun send(obj: JsonObject) {
            synchronized(writer) {
                writer.write(obj.toString()); writer.newLine(); writer.flush()
            }
        }
        fun readUntilResponse(targetId: Int): JsonObject? {
            while (!processExited) {
                val line = reader.readLine() ?: return null
                if (line.isBlank()) continue
                val obj = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                val id = (obj["id"] as? JsonPrimitive)?.content?.toIntOrNull()
                val method = jsonStr(obj, "method")
                if (method != null && id != null) {
                    send(buildJsonObject {
                        put("jsonrpc", "2.0"); put("id", id)
                        put("error", buildJsonObject { put("code", -32601); put("message", "Canopy does not expose $method") })
                    })
                    continue
                }
                if (id == targetId && (obj.containsKey("result") || obj.containsKey("error"))) return obj
            }
            return null
        }
        val initId = nextId.incrementAndGet()
        send(buildJsonObject {
            put("jsonrpc", "2.0"); put("id", initId); put("method", "initialize")
            put("params", buildJsonObject {
                put("protocolVersion", 1)
                put("clientCapabilities", buildJsonObject {
                    put("fs", buildJsonObject { put("readTextFile", false); put("writeTextFile", false) })
                    put("terminal", false)
                })
            })
        })
        val initResp = readUntilResponse(initId)
        if (initResp == null) {
            val reason = stderrText()
            val detail = when {
                reason.isNotBlank() -> "initialize 失败：${reason.take(300)}"
                process.isAlive -> "initialize 超时（$timeoutMs ms）"
                else -> "initialize 无响应（进程退出码 ${runCatching { process.exitValue() }.getOrNull() ?: "?"}）"
            }
            return AcpAgentInfo(spec.id, spec.displayName, spec.description, executable.absolutePath, "", AcpStatus.UNAVAILABLE,
                detail, launchArgs = spec.args, launchEnv = spec.extraEnv, installHint = spec.installHint, registryId = spec.registryId)
        }
        val initError = initResp["error"]
        if (initError != null) {
            val (status, detail) = sessionErrorStatus(initError)
            return AcpAgentInfo(spec.id, spec.displayName, spec.description, executable.absolutePath, "", status, detail,
                launchArgs = spec.args, launchEnv = spec.extraEnv, installHint = spec.installHint, registryId = spec.registryId)
        }
        val init = AcpInitializeInfo.parse(initResp["result"] as? JsonObject ?: JsonObject(emptyMap()))
        val newId = nextId.incrementAndGet()
        send(buildJsonObject {
            put("jsonrpc", "2.0"); put("id", newId); put("method", "session/new")
            put("params", buildJsonObject {
                put("cwd", cwd.absolutePath)
                put("mcpServers", kotlinx.serialization.json.buildJsonArray { })
            })
        })
        val newResp = readUntilResponse(newId)
        return if (newResp == null) {
            val reason = stderrText()
            handshakeInfo(
                spec, executable.absolutePath, init,
                initializeError = null,
                sessionResult = null,
                sessionError = JsonObject(mapOf("message" to JsonPrimitive(
                    when {
                        reason.isNotBlank() -> reason.take(300)
                        process.isAlive -> "session/new 超时（$timeoutMs ms）"
                        else -> "session/new 无响应"
                    }
                ))),
            )
        } else {
            handshakeInfo(
                spec, executable.absolutePath, init,
                initializeError = null,
                sessionResult = newResp["result"] as? JsonObject,
                sessionError = newResp["error"],
            )
        }
    } catch (e: Exception) {
        val reason = stderrText()
        val detail = when {
            reason.isNotBlank() -> "initialize 失败：${reason.take(300)}"
            else -> e.message ?: e.javaClass.simpleName
        }
        return AcpAgentInfo(spec.id, spec.displayName, spec.description, executable.absolutePath, "", AcpStatus.UNAVAILABLE,
            detail,
            launchArgs = spec.args, launchEnv = spec.extraEnv, installHint = spec.installHint, registryId = spec.registryId)
    } finally {
        cleanup()
    }
}

private fun enrich(candidate: AcpLaunchCandidate, probed: AcpAgentInfo): AcpAgentInfo = probed.copy(
    id = candidate.spec.id,
    displayName = candidate.spec.displayName,
    description = candidate.spec.description,
    executablePath = candidate.executable.absolutePath,
    version = probed.version.ifBlank { candidate.installedVersion.orEmpty() },
    detail = probed.detail,
    source = candidate.source,
    launchArgs = candidate.spec.args,
    launchEnv = candidate.spec.extraEnv,
    installHint = candidate.spec.installHint,
    registryVersion = candidate.registryVersion,
    registryId = candidate.registryId,
)

/**
 * 注册表驱动的完整探测：只用本机已存在的入口（安装的二进制 / npm 包 / npx 缓存 / CLI 别名），
 * 真实握手；每个 id 依次尝试候选直到非 UNAVAILABLE（NEEDS_AUTH 算已检测到，不可用则保留首个失败原因）。
 * 未安装的条目不伪造进结果；偏好设置里的「ACP 注册表」目录负责展示它们的安装方式。
 */
fun discoverInstalledAcpAgents(
    env: Map<String, String> = System.getenv(),
    home: File = File(System.getProperty("user.home")),
    registry: AcpRegistry = AcpRegistry.load(),
    extraPaths: List<File> = emptyList(),
    platformKeys: List<String> = hostPlatformKeys(),
    probe: (AcpAgentSpec, File) -> AcpAgentInfo = { spec, exe -> probeAcpAgent(spec, exe, home) },
): List<AcpAgentInfo> {
    data class Group(val id: String, val candidates: List<AcpLaunchCandidate>)
    val groups = ArrayList<Group>()
    registry.agents.forEach { agent ->
        val c = registryCandidates(agent, env, home, extraPaths, platformKeys)
        if (c.isNotEmpty()) groups += Group(agent.id, c)
    }
    LOCAL_ACP_SUPPLEMENTAL_SPECS.forEach { spec ->
        val c = supplementalCandidates(spec, env, home, extraPaths)
        if (c.isNotEmpty()) groups += Group(spec.id, c)
    }
    if (groups.isEmpty()) return emptyList()
    val pool = Executors.newFixedThreadPool(min(4, groups.size)) { r ->
        Thread(r, "acp-registry-probe").apply { isDaemon = true }
    }
    try {
        val futures = groups.map { group ->
            pool.submit(Callable {
                var firstFailure: AcpAgentInfo? = null
                for (candidate in group.candidates) {
                    val result = enrich(candidate, probe(candidate.spec, candidate.executable))
                    if (result.status != AcpStatus.UNAVAILABLE) return@Callable result
                    if (firstFailure == null) firstFailure = result
                    // 同 id 的下一个候选（如旧适配器缓存）仍值得试；全都失败保留首个原因。
                }
                firstFailure
            })
        }
        val detected = futures.mapIndexedNotNull { idx, f ->
            try {
                f.get(20, TimeUnit.SECONDS)
            } catch (e: Exception) {
                f.cancel(true)
                val g = groups[idx]
                val c = g.candidates.first()
                AcpAgentInfo(
                    c.spec.id, c.spec.displayName, c.spec.description, c.executable.absolutePath,
                    c.installedVersion.orEmpty(), AcpStatus.UNAVAILABLE,
                    "探测超时或异常：${e.message ?: e.javaClass.simpleName}",
                    source = c.source, launchArgs = c.spec.args, launchEnv = c.spec.extraEnv,
                    installHint = c.spec.installHint, registryVersion = c.registryVersion, registryId = c.registryId,
                )
            }
        }.sortedBy { it.displayName.lowercase() }
        if (env["CANOPY_ACP_DEBUG"] == "1") {
            detected.forEach { d ->
                System.err.println("ACP_DETECT id=${d.id} status=${d.status} source=${d.source} exe=${d.executablePath} detail=${d.detail.take(160).replace("\n", " | ")}")
            }
        }
        return detected
    } finally {
        pool.shutdownNow()
    }
}

/** 显式 spec 探测（判据 / 旧调用点）：只在 spec.commands 指定的命令里找可执行并握手。 */
fun discoverAcpAgents(
    env: Map<String, String> = System.getenv(),
    home: File = File(System.getProperty("user.home")),
    specs: List<AcpAgentSpec> = ACP_AGENT_SPECS,
    extraPaths: List<File> = emptyList(),
    probe: (AcpAgentSpec, File) -> AcpAgentInfo = { spec, exe -> probeAcpAgent(spec, exe, home) },
): List<AcpAgentInfo> {
    val candidates = specs.mapNotNull { spec -> findAcpExecutable(spec, env, home, extraPaths)?.let { spec to it } }
    if (candidates.isEmpty()) return emptyList()
    val pool = Executors.newFixedThreadPool(min(4, candidates.size)) { r ->
        Thread(r, "acp-probe").apply { isDaemon = true }
    }
    try {
        val futures = candidates.map { (spec, exe) ->
            pool.submit(Callable { probe(spec, exe) })
        }
        return futures.mapIndexed { idx, future ->
            val (spec, exe) = candidates[idx]
            try {
                future.get(15, TimeUnit.SECONDS)
            } catch (e: Exception) {
                future.cancel(true)
                AcpAgentInfo(spec.id, spec.displayName, spec.description, exe.absolutePath, "", AcpStatus.UNAVAILABLE,
                    "探测超时或异常：${e.message ?: e.javaClass.simpleName}")
            }
        }
    } finally {
        pool.shutdownNow()
    }
}
