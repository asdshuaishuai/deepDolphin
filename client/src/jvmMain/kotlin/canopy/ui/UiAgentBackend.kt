// UiAgentBackend.kt —— 设置页选择的 agent 后端在 UI 业务动作里的统一构造点。
package canopy.ui

import canopy.agent.SystemAgent
import canopy.ai.AgentBackend
import canopy.ai.AgentBackendMode
import canopy.ai.AgentRouter
import canopy.ai.AIConfig

object UiAgentBackend {
    fun create(engineBin: String, cfg: AIConfig, systemAgents: List<SystemAgent>): AgentBackend {
        val mode = when (ConfStore.readKey("ai.agentBackend")) {
            "koog" -> AgentBackendMode.KOOG
            "system" -> AgentBackendMode.SYSTEM
            else -> AgentBackendMode.AUTO
        }
        val selected = systemAgents.firstOrNull { it.id == ConfStore.readKey("ai.systemAgentId") }
        val allowWrites = ConfStore.readKey("ai.systemAgentAllowWrites") == "true"
        return AgentRouter(engineBin, cfg, mode, selected, allowWrites).select()
    }
}
