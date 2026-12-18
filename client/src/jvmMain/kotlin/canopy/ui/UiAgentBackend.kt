// UiAgentBackend.kt —— 设置页选择的 agent 后端在 UI 业务动作里的统一构造点。
//
// v0.4 起设置页只有一个 Agent 列表：内置默认排第一（conf 键 agent.default = "builtin"），
// 其余是本机探测到的 ACP Agent。没有 agent.default 键时保留旧三选一逻辑，兼容既有安装。
// 选了 ACP 但运行时找不到可执行文件：不静默回退——NoteFallbackBackend 会把原因写进 AI 日志再委托内置默认。
package canopy.ui

import canopy.agent.AcpAgentInfo
import canopy.agent.AcpPermissionMode
import canopy.agent.AcpRegistry
import canopy.agent.AcpStatus
import canopy.agent.BUILTIN_AGENT_ID
import canopy.agent.LOCAL_ACP_SUPPLEMENTAL_SPECS
import canopy.agent.SystemAgent
import canopy.agent.permissionKey
import canopy.agent.resolveAcpLaunch
import canopy.ai.AcpAgentBackend
import canopy.ai.AgentBackend
import canopy.ai.AgentBackendMode
import canopy.ai.AgentRouter
import canopy.ai.AIConfig
import canopy.ai.KoogAgentBackend
import canopy.ai.NoteFallbackBackend

object UiAgentBackend {
    fun create(engineBin: String, cfg: AIConfig, systemAgents: List<SystemAgent>): AgentBackend {
        val selected = ConfStore.readKey("agent.default")
        if (selected != null) {
            if (selected.isBlank() || selected == BUILTIN_AGENT_ID) return KoogAgentBackend(engineBin, cfg)
            // 注册表驱动解析：PATH / npm 全局 / npx 缓存 / 本地 CLI 别名，带注册表 args 与 env。
            val resolved = resolveAcpLaunch(selected)
            if (resolved != null) {
                val info = AcpAgentInfo(
                    id = resolved.spec.id,
                    displayName = resolved.spec.displayName,
                    description = resolved.spec.description,
                    executablePath = resolved.executable.absolutePath,
                    version = resolved.installedVersion.orEmpty(),
                    status = AcpStatus.READY,
                    detail = "ACP（${resolved.source}）",
                    source = resolved.source,
                    launchArgs = resolved.spec.args,
                    launchEnv = resolved.spec.extraEnv,
                    installHint = resolved.spec.installHint,
                    registryVersion = resolved.registryVersion,
                    registryId = resolved.registryId,
                )
                val mode = AcpPermissionMode.fromWire(ConfStore.readKey(permissionKey(selected)))
                return AcpAgentBackend(engineBin, resolved.spec, info, mode)
            }
            val known = AcpRegistry.load().byId(selected) != null ||
                LOCAL_ACP_SUPPLEMENTAL_SPECS.any { it.id == selected }
            val reason = if (!known) "未知的 ACP Agent「$selected」"
            else "本机找不到可启动入口（ACP 注册表已查 PATH / npm 全局 / npx 缓存）"
            return NoteFallbackBackend(
                KoogAgentBackend(engineBin, cfg),
                "$reason，已回退到内置 Canopy Agent",
            )
        }
        val mode = when (ConfStore.readKey("ai.agentBackend")) {
            "koog" -> AgentBackendMode.KOOG
            "system" -> AgentBackendMode.SYSTEM
            else -> AgentBackendMode.AUTO
        }
        val legacy = systemAgents.firstOrNull { it.id == ConfStore.readKey("ai.systemAgentId") }
        val allowWrites = ConfStore.readKey("ai.systemAgentAllowWrites") == "true"
        return AgentRouter(engineBin, cfg, mode, legacy, allowWrites).select()
    }
}
