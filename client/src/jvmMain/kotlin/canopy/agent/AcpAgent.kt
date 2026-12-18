// AcpAgent.kt —— ACP（Agent Client Protocol）Agent 探测、单列表模型与权限策略。
//
// 【为什么一个列表】设置里只有一个 Agent 清单：首项永远是内置默认的 Canopy Agent（不写框架名），
// 其余条目只来自 ACP 探测（真实可执行 + initialize/session-new 握手通过）。不再暴露「自动 / 内置 /
// 系统 Agent」三选一。协议与注册表：https://agentclientprotocol.com/get-started/registry
// 【探测纪律】只探测已知 ACP 命令（不跑 PATH 上任意同名脚本，不自动安装 npm/uvx 包）；握手失败
// 如实列出原因；注册表仅作入口展示。ACP Agent 使用自己的登录态，客户端不传 API Key。
// 【权限纪律】默认只读：写入 / 命令权限请求一律拒绝；「每次询问」经 AcpPermissionCenter 交给界面确认；
// 只有用户显式选「允许写操作」才自动批准。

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
 * 一次只保留一个 pending（同一后端按任务串行运行）；新的请求会以取消结束旧等待，避免悬挂。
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

data class AcpAgentSpec(
    val id: String,
    val displayName: String,
    val description: String,
    val commands: List<String>,
    val args: List<String>,
    val installHint: String,
)

/** 本机可能已安装的 ACP 入口。commandNames 必须是对应 ACP 适配器 / ACP 模式，不猜任意 CLI。 */
val ACP_AGENT_SPECS: List<AcpAgentSpec> = listOf(
    AcpAgentSpec(
        "claude-code", "Claude Code",
        "Claude Code over ACP (Zed adapter)",
        listOf("claude-code-acp"), emptyList(),
        "npm install -g @zed-industries/claude-code-acp",
    ),
    AcpAgentSpec(
        "codex", "Codex",
        "Codex over ACP",
        listOf("codex-acp"), emptyList(),
        "npm install -g @zed-industries/codex-acp",
    ),
    AcpAgentSpec(
        "gemini", "Gemini CLI",
        "Gemini CLI in ACP mode",
        listOf("gemini"), listOf("--experimental-acp"),
        "npm install -g @google/gemini-cli",
    ),
    AcpAgentSpec(
        "opencode", "OpenCode",
        "OpenCode over ACP",
        listOf("opencode"), listOf("acp"),
        "Install OpenCode and use `opencode acp`",
    ),
    AcpAgentSpec(
        "goose", "Goose",
        "Goose over ACP",
        listOf("goose"), listOf("acp"),
        "Install Goose and use `goose acp`",
    ),
    AcpAgentSpec(
        "qwen", "Qwen Code",
        "Qwen Code in ACP mode",
        listOf("qwen"), listOf("--experimental-acp"),
        "npm install -g @qwen-code/qwen-code",
    ),
)

data class AcpAgentInfo(
    val id: String,
    val displayName: String,
    val description: String,
    val executablePath: String?,
    val version: String,
    val status: AcpStatus,
    val detail: String,
    val authMethods: List<String> = emptyList(),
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
        .sortedBy { it.displayName.lowercase() }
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
            )
        }
    return listOf(builtin) + rest
}

/**
 * 已保存的选择 → 当前可用条目：不存在 / 不可选的（如已卸载、握手失败）一律回退内置默认，
 * 但设置页会保留检测列表把原因显示出来。
 */
fun resolveSelectedAgent(rack: List<AgentRackEntry>, savedId: String?): AgentRackEntry {
    val builtin = rack.firstOrNull { it.builtin } ?: builtinAgentEntry()
    if (savedId.isNullOrBlank()) return builtin
    return rack.firstOrNull { it.id == savedId && it.selectable } ?: builtin
}

/** 旧设置（ai.agentBackend / ai.systemAgentId）迁移到新单列表：只映射已检测到的 ACP id，其余落内置默认。 */
fun migrateLegacyAgentSelection(legacyBackend: String?, legacySystemId: String?, detectedIds: Set<String>): String {
    if (legacyBackend == "system" || legacyBackend == "auto") {
        val legacy = legacySystemId?.trim().orEmpty()
        if (legacy.isNotBlank() && legacy in detectedIds && legacy != BUILTIN_AGENT_ID) return legacy
    }
    return BUILTIN_AGENT_ID
}

/** 权限策略选择：只读拒绝、允许写批准；ASK 由界面决定（这里返回 null，调用方走 AcpPermissionCenter）。 */
fun choosePermissionOption(options: List<AcpPermissionOption>, mode: AcpPermissionMode): String? = when (mode) {
    AcpPermissionMode.READ_ONLY -> (options.firstOrNull { it.kind == "reject_once" }
        ?: options.firstOrNull { it.kind == "reject_always" })?.optionId
    AcpPermissionMode.ALLOW_WRITES -> (options.firstOrNull { it.kind == "allow_once" }
        ?: options.firstOrNull { it.kind == "allow_always" })?.optionId
    AcpPermissionMode.ASK -> null
}

fun permissionKey(agentId: String): String = "agent.permission.$agentId"

// ══════════════════ 探测 / 握手 ══════════════════

private fun jsonStr(obj: JsonObject?, key: String): String? =
    (obj?.get(key) as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }

/** initialize 结果里的 agent 信息（缺字段不猜：版本 / authMethods 可缺席）。 */
data class AcpInitializeInfo(
    val name: String,
    val version: String,
    val authMethods: List<String>,
    val protocolVersion: Int?,
) {
    companion object {
        fun parse(result: JsonObject): AcpInitializeInfo {
            val agentInfo = result["agentInfo"] as? JsonObject
            val auth = (result["authMethods"] as? JsonArray)?.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                jsonStr(o, "id") ?: jsonStr(o, "name")
            }.orEmpty()
            val version = (result["protocolVersion"] as? JsonPrimitive)?.content?.toIntOrNull()
            return AcpInitializeInfo(
                name = jsonStr(agentInfo, "name") ?: jsonStr(agentInfo, "title").orEmpty(),
                version = jsonStr(agentInfo, "version").orEmpty(),
                authMethods = auth,
                protocolVersion = version,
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

/** 握手结果组装（纯函数，判据见 AcpAgentTest）：缺 sessionId 不等于成功。 */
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
        )
    }
    if (sessionResult != null) {
        val sessionId = jsonStr(sessionResult, "sessionId")
        if (!sessionId.isNullOrBlank()) {
            return AcpAgentInfo(
                spec.id, spec.displayName, spec.description, executablePath,
                initialize.version, AcpStatus.READY, "ACP 握手成功",
                initialize.authMethods,
            )
        }
        val err = sessionError ?: JsonObject(emptyMap())
        val (status, detail) = sessionErrorStatus(err)
        return AcpAgentInfo(
            spec.id, spec.displayName, spec.description, executablePath,
            initialize.version, status, if (detail.isBlank()) "session/new 未返回 sessionId" else detail,
            initialize.authMethods,
        )
    }
    val (status, detail) = sessionErrorStatus(sessionError)
    return AcpAgentInfo(
        spec.id, spec.displayName, spec.description, executablePath,
        initialize.version, status, detail, initialize.authMethods,
    )
}

internal fun candidateDirs(env: Map<String, String>, home: File, extra: List<File>): List<File> {
    val dirs = buildList {
        env["PATH"].orEmpty().split(File.pathSeparator).filter { it.isNotBlank() }.forEach { add(File(it)) }
        add(File(home, ".local/bin"))
        add(File(home, ".npm-global/bin"))
        extra.forEach { add(it) }
    }
    return dirs.distinctBy { it.absolutePath }
}

fun findAcpExecutable(spec: AcpAgentSpec, env: Map<String, String> = System.getenv(), home: File = File(System.getProperty("user.home")), extraPaths: List<File> = emptyList()): File? {
    val dirs = candidateDirs(env, home, extraPaths)
    val isWindows = System.getProperty("os.name").lowercase().contains("win")
    val suffixes = if (isWindows) listOf("", ".exe", ".cmd", ".bat") else listOf("")
    return spec.commands.firstNotNullOfOrNull { cmd ->
        dirs.asSequence()
            .flatMap { d -> suffixes.asSequence().map { File(d, cmd + it) } }
            .firstOrNull { it.isFile && it.canExecute() }
    }
}

/**
 * 真实握手：启动 -> initialize -> session/new -> 立即清理。
 * 超时由看门狗强制杀进程；任何一步失败都返回带原因的不可用 / 需要登录条目，不抛给 UI。
 */
fun probeAcpAgent(
    spec: AcpAgentSpec,
    executable: File,
    cwd: File = File(System.getProperty("user.home")),
    timeoutMs: Long = 5_000,
): AcpAgentInfo {
    val process: Process
    try {
        process = ProcessBuilder(listOf(executable.absolutePath) + spec.args)
            .directory(cwd)
            .apply { environment()["CANOPY_ACP_CLIENT"] = "canopy" }
            .start()
    } catch (e: Exception) {
        return AcpAgentInfo(spec.id, spec.displayName, spec.description, executable.absolutePath, "", AcpStatus.UNAVAILABLE, "无法启动：${e.message ?: e.javaClass.simpleName}")
    }
    val stderr = StringBuilder()
    val stderrThread = Thread {
        runCatching {
            process.errorStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val chunk = reader.readText().takeLast(2_000)
                synchronized(stderr) { stderr.append(chunk) }
            }
        }
    }.apply { isDaemon = true; start() }
    val watchdog = Thread {
        runCatching {
            if (process.isAlive) {
                Thread.sleep(timeoutMs)
                if (process.isAlive) process.destroyForcibly()
            }
        }
    }.apply { isDaemon = true; start() }
    val finished = java.util.concurrent.atomic.AtomicBoolean(false)
    fun cleanup() {
        finished.set(true)
        runCatching { process.outputStream.close() }
        runCatching { process.descendants().forEach { it.destroyForcibly() } }
        runCatching { process.destroyForcibly() }
        runCatching { process.waitFor(300, TimeUnit.MILLISECONDS) }
        runCatching { stderrThread.join(200) }
        runCatching { watchdog.interrupt() }
    }
    try {
        val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
        val reader = process.inputStream.bufferedReader(Charsets.UTF_8)
        val nextId = java.util.concurrent.atomic.AtomicInteger(0)
        fun send(obj: JsonObject) {
            synchronized(writer) {
                writer.write(obj.toString())
                writer.newLine()
                writer.flush()
            }
        }
        fun readUntilResponse(targetId: Int): JsonObject? {
            while (!finished.get()) {
                val line = reader.readLine() ?: return null
                if (line.isBlank()) continue
                val obj = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                val id = (obj["id"] as? JsonPrimitive)?.content?.toIntOrNull()
                val method = jsonStr(obj, "method")
                if (method != null && id != null) {
                    // Agent 反向请求：握手阶段只开放最小客户端能力，明确回 method not found。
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
            val reason = synchronized(stderr) { stderr.toString().trim() }
            return AcpAgentInfo(spec.id, spec.displayName, spec.description, executable.absolutePath, "", AcpStatus.UNAVAILABLE,
                if (reason.isBlank()) "initialize 无响应（超时或进程退出）" else "initialize 失败：${reason.take(300)}")
        }
        val initError = initResp["error"]
        if (initError != null) {
            val (status, detail) = sessionErrorStatus(initError)
            return AcpAgentInfo(spec.id, spec.displayName, spec.description, executable.absolutePath, "", status, detail)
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
            val reason = synchronized(stderr) { stderr.toString().trim() }
            handshakeInfo(
                spec, executable.absolutePath, init,
                initializeError = null,
                sessionResult = null,
                sessionError = JsonObject(mapOf("message" to JsonPrimitive(if (reason.isBlank()) "session/new 无响应" else reason.take(300)))),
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
        val reason = synchronized(stderr) { stderr.toString().trim() }
        return AcpAgentInfo(spec.id, spec.displayName, spec.description, executable.absolutePath, "", AcpStatus.UNAVAILABLE,
            e.message ?: reason.take(200).ifBlank { e.javaClass.simpleName })
    } finally {
        cleanup()
    }
}

/**
 * 探测本机已安装的 ACP Agent：只对找到可执行文件的 spec 做握手（并行，避免 6×5s 串行）。
 * 不修改任何配置、不安装软件包；测试可注入 probe 与空 PATH，不依赖本机装了什么。
 */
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
