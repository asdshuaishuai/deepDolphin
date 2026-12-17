// SystemAgentDiscovery.kt —— 系统已安装编码 agent 的可执行探测。
//
// 【为什么不能只看配置目录】`.codex/` 存在不代表 codex 可执行；反过来，PATH 上有二进制也
// 不代表它支持 headless / JSON / MCP。这里把「已安装」「已配置」「能力」拆开探测，UI 才
// 不会把不可运行的后端当成可用 AI。
package canopy.agent

import java.io.File
import java.util.concurrent.TimeUnit

enum class AgentCapability { HEADLESS, JSON, NDJSON, MCP, PLAN, RESUME }

data class SystemAgent(
    val id: String,
    val displayName: String,
    val executable: File,
    val version: String,
    val capabilities: Set<AgentCapability>,
)

data class SystemAgentDiscovery(
    val agents: List<SystemAgent>,
    val configuredButMissing: List<String>,
)

data class AgentCandidate(val id: String, val displayName: String, val binaryNames: List<String>)

/** 只探测已知 agent；不执行 PATH 上任意同名脚本。 */
val AGENT_CANDIDATES: List<AgentCandidate> = listOf(
    AgentCandidate("claude-code", "Claude Code", listOf("claude")),
    AgentCandidate("codex", "Codex", listOf("codex")),
    AgentCandidate("gemini", "Gemini CLI", listOf("gemini")),
    AgentCandidate("opencode", "OpenCode", listOf("opencode")),
    AgentCandidate("aider", "Aider", listOf("aider")),
    AgentCandidate("cursor-agent", "Cursor Agent", listOf("cursor-agent")),
    AgentCandidate("goose", "Goose", listOf("goose")),
    AgentCandidate("cline", "Cline", listOf("cline")),
    AgentCandidate("command-code", "Command Code", listOf("command-code", "commandcode")),
)

internal fun candidatePaths(env: Map<String, String>, home: File, extra: List<File> = emptyList()): List<File> = buildList {
    env["PATH"].orEmpty().split(File.pathSeparator).filter { it.isNotBlank() }.forEach { add(File(it)) }
    add(File(home, ".local/bin"))
    extra.forEach { add(it) }
}

internal fun configuredAgentHints(home: File): List<String> = buildList {
    if (File(home, ".claude.json").isFile) add("claude-code")
    if (File(home, ".codex").isDirectory) add("codex")
    if (File(home, ".config/opencode").isDirectory) add("opencode")
    if (File(home, ".aider").isDirectory) add("aider")
}

/** help 文本到能力的纯映射；判据不依赖本机装了哪些 agent。 */
internal fun capabilitiesFromHelp(id: String, help: String): Set<AgentCapability> = buildSet {
    val h = help.lowercase()
    if (id in setOf("claude-code", "codex", "gemini", "opencode", "cursor-agent", "goose", "cline", "command-code")) {
        add(AgentCapability.HEADLESS)
    }
    if (h.contains("--json") || h.contains("json output") || h.contains("jsonl") || h.contains("stream-json")) add(AgentCapability.JSON)
    if (h.contains("ndjson") || h.contains("jsonl") || h.contains("stream-json")) add(AgentCapability.NDJSON)
    if (h.contains("mcp") || h.contains("model context protocol")) add(AgentCapability.MCP)
    if (h.contains("--plan") || h.contains("plan mode") || h.contains("permission-mode plan") || h.contains("read-only")) add(AgentCapability.PLAN)
    if (h.contains("--resume") || h.contains("resume session") || h.contains("continue")) add(AgentCapability.RESUME)
}

private fun probe(executable: File, flag: String, timeoutSec: Long = 6): String {
    if (!executable.isFile || !executable.canExecute()) return ""
    return try {
        val p = ProcessBuilder(executable.absolutePath, flag).redirectErrorStream(true).start()
        if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            return ""
        }
        p.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.take(32_768)
    } catch (_: Exception) {
        ""
    }
}

fun discoverSystemAgents(
    env: Map<String, String> = System.getenv(),
    home: File = File(System.getProperty("user.home")),
    extraPaths: List<File> = emptyList(),
): SystemAgentDiscovery {
    val dirs = candidatePaths(env, home, extraPaths).distinctBy { it.absolutePath }
    val found = mutableListOf<SystemAgent>()
    for (candidate in AGENT_CANDIDATES) {
        val executable = candidate.binaryNames.firstNotNullOfOrNull { name ->
            dirs.map { File(it, name) }.firstOrNull { it.isFile && it.canExecute() }
        } ?: continue
        val version = probe(executable, "--version").lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()
        val help = probe(executable, "--help")
        found += SystemAgent(
            id = candidate.id,
            displayName = candidate.displayName,
            executable = executable,
            version = version,
            capabilities = capabilitiesFromHelp(candidate.id, help),
        )
    }
    val foundIds = found.map { it.id }.toSet()
    return SystemAgentDiscovery(
        agents = found.sortedBy { it.displayName },
        configuredButMissing = configuredAgentHints(home).filter { it !in foundIds },
    )
}
