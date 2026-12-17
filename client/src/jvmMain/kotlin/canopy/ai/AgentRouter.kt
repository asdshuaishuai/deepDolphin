// AgentRouter.kt —— 内置 Koog 与系统 agent 的选择策略。
package canopy.ai

import canopy.agent.SystemAgent

enum class AgentBackendMode { AUTO, KOOG, SYSTEM }

class AgentRouter(
    private val engineBin: String,
    private val cfg: AIConfig,
    private val mode: AgentBackendMode = AgentBackendMode.AUTO,
    private val systemAgent: SystemAgent? = null,
    private val systemAgentAllowWrites: Boolean = false,
) {
    fun select(): AgentBackend = when (mode) {
        AgentBackendMode.KOOG -> KoogAgentBackend(engineBin, cfg)
        AgentBackendMode.SYSTEM -> systemAgent?.let { ExternalAgentBackend(it, systemAgentAllowWrites) }
            ?: error("未发现可用的系统 agent")
        AgentBackendMode.AUTO -> systemAgent?.let { ExternalAgentBackend(it, systemAgentAllowWrites) }
            ?: KoogAgentBackend(engineBin, cfg)
    }
}
