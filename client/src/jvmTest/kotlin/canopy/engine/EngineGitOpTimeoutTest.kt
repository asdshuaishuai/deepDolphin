package canopy.engine

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 面板级 git 操作的客户端超时必须让引擎先说话。
 *
 * 引擎侧（AGENTS.md 不变量 141）：pull/push/fetch 预算 300s，commit/stash/unstash 120s，杀掉子进程后
 * 再给 2s 收尾。客户端超时若 ≤ 引擎预算，慢 push 的结果就是客户端那句笼统的「引擎超时 300 秒」，
 * 而引擎那句「操作被掐断、结果未知、先核对再重试」根本没机会送回来——用户的自然反应是重试，
 * 而重试正是半更新状态下最不该做的事。负控：把常量改回 120 → 本判据红。
 */
class EngineGitOpTimeoutTest {
    @Test
    fun gitOpTimeoutCoversEngineNetworkBudgetPlusKillGrace() {
        val engineNetworkBudgetSec = 300L
        val killGraceSec = 2L
        assertTrue(
            GIT_OP_CLIENT_TIMEOUT_SEC >= engineNetworkBudgetSec + killGraceSec,
            "gitOp 客户端超时 ${GIT_OP_CLIENT_TIMEOUT_SEC}s 必须 ≥ 引擎网络预算 300s + 宽限 2s",
        )
    }
}
