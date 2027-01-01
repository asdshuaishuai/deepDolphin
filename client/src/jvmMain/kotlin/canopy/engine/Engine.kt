// Engine.kt —— 引擎命令封装（C1/C2/C4/C8/C9 的数据动作层）。
//
// 【单一入口】全部经 EngineLocator.run（子进程 + NO_COLOR）；UI 一律在协程 IO 里调。
// 【超时预算】与 mac/BUI 对位：宁可等也不要半截数据。

package canopy.engine

import canopy.ui.L10n
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

open class EngineException(val userMessage: String, cause: Throwable? = null) : Exception(userMessage, cause)

/** 用户主动停止了这次引擎调用（mac StopDecision：stopped ≠ failed，不报成失败）。 */
class EngineStoppedException : EngineException("stopped")

/** 面板级 git 操作的客户端超时（秒）：引擎网络类预算 300s + 杀进程宽限 2s + 余量（引擎 AGENTS.md 不变量 141）。 */
internal const val GIT_OP_CLIENT_TIMEOUT_SEC: Long = 330L

open class Engine(val bin: String) {

    companion object {
        /**
         * merge 回传的 algorithm 载荷编码器（mergePatchConfidence 用）：
         * 显式 null（contractJson 的 explicitNulls=false 会把 signals 里的
         * null 键——S4/S7 = 分母 0 的披露事实——整个丢掉）+ 缺省值照发
         * （投影不重写字段清单）。internal：判据直接测这一份，不复制配置。
         */
        internal val mergeRoundTripJson: Json =
            Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }


    private val quiet = listOf("--json", "--quiet")
    private val json = listOf("--json")

    /**
     * 引擎 JSON 调用的唯一入口。失败判定两条（二次验证抓到：两条都曾缺失，失败被报成成功）：
     *   1. exit≠0 = 这次调用失败，**即便 stdout 能解码**——引擎失败时打的是裸 {error,code,message}
     *      或 {code,message}，按回执解码会得到全默认值，界面显示「文档 0 处变更 ✓」。
     *      只有 status 享「exit≠0 但载荷完整」的待遇（全部项目采集失败也先打完整 JSON 再 exit 1）。
     *   2. 原因优先级：stdout 里的 message → stderr 首个非空行 → stdout 首行 → 「无输出」。
     */
    private suspend fun <T> call(
        serializer: KSerializer<T>,
        args: List<String>,
        timeoutSec: Long = 300,
        tolerateNonZeroExit: Boolean = false,
    ): T = withContext(Dispatchers.IO) {
        val full = args + json
        val (rc, out, err) = EngineLocator.runSplit(bin, full, timeoutSec)
        if (rc == EngineLocator.STOPPED_RC) throw EngineStoppedException()
        val stderrWhy = err.trim().lineSequence().firstOrNull { it.isNotBlank() }
        fun fail(cause: Throwable? = null): Nothing = throw EngineException(
            L10n.t("err.exitCode", rc) + "：" + (
                engineMessageOf(out)
                    ?: stderrWhy
                    ?: out.trim().lineSequence().firstOrNull()?.take(120)
                    ?: L10n.t("cmp.err.noOutput")
                ),
            cause,
        )
        // 结构化回执型命令（git op / 更新）失败时给的是 ok=false 的回执 + 退出码 1：收下回执，原因在它自己的字段里。
        // 通用错误信封（带 message）仍按失败抛——否则会被解成一份全默认值的「回执」，引擎给的原因就丢了。
        if (rc != 0 && (!tolerateNonZeroExit || engineMessageOf(out) != null)) fail()
        try {
            decodeOrThrow(serializer, out)
        } catch (e: Exception) {
            if (rc != 0) fail(e)
            throw EngineException(
                L10n.t("cmp.err.contract", e.message ?: "") + (stderrWhy?.let { "；$it" } ?: ""),
                e,
            )
        }
    }

    /** stdout 是错误信封时取出引擎给的 message；不是（或解析不了）返回 null。 */
    internal fun engineMessageOf(out: String): String? = try {
        Json.parseToJsonElement(out).let { it as? kotlinx.serialization.json.JsonObject }
            ?.get("message")?.let { it as? kotlinx.serialization.json.JsonPrimitive }?.takeIf { v -> v.isString }?.content
    } catch (_: Exception) {
        null
    }

    private suspend fun callRaw(args: List<String>, timeoutSec: Long = 300, tolerateNonZeroExit: Boolean = false): String =
        withContext(Dispatchers.IO) {
            val (rc, out, err) = EngineLocator.runSplit(bin, args + json, timeoutSec)
            if (rc == EngineLocator.STOPPED_RC) throw EngineStoppedException()
            // 结构化回执型命令：有项目读不出时引擎先打完整 JSON 再 exit 1——载荷要保留（同 call() 的口径）
            if (rc != 0 && (!tolerateNonZeroExit || engineMessageOf(out) != null)) throw EngineException(
                L10n.t("err.exitCode", rc) + "：" + (
                    engineMessageOf(out)
                        ?: err.trim().lineSequence().firstOrNull { it.isNotBlank() }
                        ?: out.trim().lineSequence().firstOrNull() ?: L10n.t("cmp.err.noOutput")
                ),
            )
            out
        }

    // ── 读 ──
    suspend fun status(project: String? = null): StatusEnvelope =
        call(
            StatusEnvelope.serializer(),
            listOf("status") + (project?.let { listOf(it) } ?: emptyList()),
            60,
            tolerateNonZeroExit = true, // 有项目采集失败时引擎先打完整 JSON 再 exit 1：载荷要保留
        )

    suspend fun dashboard(): DashboardData = call(DashboardData.serializer(), listOf("dashboard"), 180)

    suspend fun milestoneList(): MilestoneList = call(MilestoneList.serializer(), listOf("milestone", "list"), 60)

    suspend fun docs(project: String): DocsPayload = call(DocsPayload.serializer(), listOf("docs", project), 60)

    suspend fun journal(project: String, limit: Int = 30): JournalPayload =
        call(JournalPayload.serializer(), listOf("journal", project, "--limit", limit.toString()), 60)

    suspend fun tools(): String = callRaw(listOf("tools"), 30)

    // ── 写（C9）──
    suspend fun milestoneAdd(project: String, name: String, tag: String?, date: String?, desc: String?): MilestoneAddReceipt {
        val args = mutableListOf("milestone", "add", project, name)
        if (!tag.isNullOrBlank()) args += listOf("--tag", tag)
        if (!date.isNullOrBlank()) args += listOf("--date", date)
        if (!desc.isNullOrBlank()) args += listOf("--desc", desc)
        return call(MilestoneAddReceipt.serializer(), args, 60)
    }

    /** action ∈ done|reopen|drop（UI 词 open → CLI reopen 由调用方转换）。 */
    suspend fun milestoneAction(project: String, name: String, action: String): MilestoneActionReceipt =
        call(MilestoneActionReceipt.serializer(), listOf("milestone", action, project, name), 60)

    suspend fun milestoneRemove(project: String, name: String): MilestoneRemoveReceipt =
        call(MilestoneRemoveReceipt.serializer(), listOf("milestone", "remove", project, name), 60)

    // ── git（C8 白名单）──

    suspend fun gitOp(op: String, project: String, message: String? = null, paths: List<String> = emptyList()): GitOpResponse {
        val args = gitOpArgs(op, project, message, paths)
        // 330s：必须 ≥ 引擎侧预算 + 宽限，否则客户端先超时，用户只看得到一句笼统的「引擎超时」，
        // 拿不到引擎那句「操作被掐断、结果未知、先核对再重试」（引擎 AGENTS.md 不变量 141）。
        // 引擎：pull/push/fetch 300s（GIT_OP_NETWORK_TIMEOUT_MS），commit/stash/unstash 120s，杀进程后再给 2s 收尾。
        // git 操作失败（没贮藏可恢复、pull 被拒、网络断了…）引擎回的是 {op, ok:false, output:原因, project} + 退出码 1：
        // 原来按「非 0 即异常」处理，原因被丢成「引擎退出码 1：{」。收下这份结构化回执，让 output 原样到界面上。
        return call(GitOpResponse.serializer(), args, GIT_OP_CLIENT_TIMEOUT_SEC, tolerateNonZeroExit = true)
    }

    /**
     * 提交速度（只读）：不传项目 = 整个项目群（综合预览的「提交速度」卡）。单项目时引擎回裸对象、多项目回
     * `{results,…}` 信封——两种形状都收。有项目读不出时引擎先打完整 JSON 再 exit 1，要容忍非 0 退出。
     */
    suspend fun velocity(weeks: Int = 12): List<VelocityReport> =
        parseVelocity(callRaw(listOf("velocity", "--weeks", weeks.toString()), 120, tolerateNonZeroExit = true))

    /** 只读提交历史：Git Tree 子组件的唯一数据源（不直接跑 git 读操作，全部经引擎）。 */
    suspend fun gitLog(project: String, limit: Int = 50): GitLogPayload =
        call(GitLogPayload.serializer(), listOf("git", "log", project, "--limit", limit.toString()), 60)

    // ── 更新（C4：浅/深；单项目/全项目）──
    // 更新失败时引擎回的是一份 ok=false 的回执 + 退出码 1（pull.output 带原因）：要收下回执而不是当成「退出码 1」丢掉原因。
    // 解不出回执（真崩了）照旧走 EngineException——call() 在 rc != 0 且解不开时仍会 fail()。
    suspend fun update(project: String, deep: Boolean): UpdateReceipt =
        call(UpdateReceipt.serializer(), listOf(if (deep) "deep" else "update", project) + quiet, deepTimeout(deep, false), tolerateNonZeroExit = true)

    suspend fun updateAll(deep: Boolean): MultiResults =
        call(MultiResults.serializer(), listOf(if (deep) "deep" else "update") + quiet, deepTimeout(deep, true))

    /** 深更新计划：只预览，不写文档；agent 基于回执中的 preview / journal / pull 生成区域计划。 */
    suspend fun deepPlan(project: String): UpdateReceipt =
        call(UpdateReceipt.serializer(), listOf("deep", project, "--dry-run") + quiet, 600)

    /** 深更新落盘：agent 计划只提供托管区域内容，引擎负责校验、备份与原子写入。 */
    suspend fun deepApply(project: String, planJson: String): UpdateReceipt = withContext(Dispatchers.IO) {
        val tmp = kotlin.io.path.createTempFile(prefix = "canopy-deep-plan-", suffix = ".json").toFile()
        try {
            tmp.writeText(planJson)
            call(UpdateReceipt.serializer(), listOf("deep", project, "--agent-plan", tmp.absolutePath) + quiet, 600)
        } finally {
            tmp.delete()
        }
    }

    private fun deepTimeout(deep: Boolean, all: Boolean): Long = when {
        deep && all -> 1800L
        deep -> 600L
        all -> 900L
        else -> 300L
    }

    // ── 项目群管理 ──
    suspend fun scan(root: String, depth: Int): ScanPayload =
        call(ScanPayload.serializer(), listOf("scan", root, "--depth", depth.toString()), 300)

    suspend fun addProject(path: String, name: String?): RegistryEntry {
        val args = mutableListOf("add", path)
        if (!name.isNullOrBlank()) args += listOf("--name", name)
        return call(RegistryEntry.serializer(), args, 30)
    }

    suspend fun removeProject(name: String): RegistryEntry =
        call(RegistryEntry.serializer(), listOf("remove", name), 30)

    suspend fun renderCheck(artifact: String, project: String): Pair<Boolean, String> =
        withContext(Dispatchers.IO) {
            val (rc, out) = EngineLocator.run(bin, listOf("render", "check", artifact, project) + json, 30)
            if (rc != 0) return@withContext Pair(false, out)
            val exists = parseRenderCheckExists(out)
            Pair(exists, out)
        }

    internal fun parseRenderCheckExists(out: String): Boolean = try {
        Json.parseToJsonElement(out).jsonObject["exists"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
    } catch (_: Exception) {
        false
    }

    // ── 图谱渲染（render index/arch：文本回执 + 产物路径；mac EngineCLI.runData 原样 args 的对位）──
    //
    // 这族命令的 stdout 是人读回执（「已重绘/已复用（产物未变）：路径 · 版本」），不是 JSON——
    // 不走 call()/callRaw()（它们会附加 --json，且失败时丢弃 stderr 原因）。
    // 回执末行/产物路径/复用判定的提取是纯函数，判据在 ui/GraphPages.kt 的 GraphParseTest。

    /** render index/arch：成功返回 stdout 全文；失败抛 EngineException（stderr 原因已在消息里）。 */
    suspend fun renderGraph(kind: String, project: String, withConfidence: Boolean = false, force: Boolean = false): String =
        withContext(Dispatchers.IO) {
            require(kind == "index" || kind == "arch") { L10n.t("cmp.err.renderKind", kind) }
            val args = mutableListOf("render", kind, project)
            if (withConfidence) args += "--confidence"
            // --force：引擎的「产物未变」复用不看置信度快照有没有新出现——纯结构旧产物
            // 会被一直复用，热力图永远缺席；数据就绪后必须强制重绘一次
            if (force) args += "--force"
            // 600s 对位 mac render 超时预算：整库重绘是分钟级，宁可等也不要半截
            val (rc, out) = EngineLocator.runMerged(bin, args, 600)
            if (rc != 0) throw EngineException(
                L10n.t("cmp.err.renderFail", kind, project, rc,
                    out.trim().lineSequence().firstOrNull() ?: L10n.t("cmp.err.noOutput")),
            )
            out
        }

    /** 引擎图谱生成 playbook：客户端只播种目标与模式，不自己拼生成步骤。 */
    suspend fun skillGraph(target: String, confidenceEvaluation: Boolean): String = withContext(Dispatchers.IO) {
        require(target == "codegraph" || target == "architecture") { "unknown graph target: $target" }
        val (rc, out) = EngineLocator.runMerged(
            bin,
            listOf(
                "skill", "graph", "--target", target,
                "--confidence-evaluation", if (confidenceEvaluation) "on" else "off",
            ),
            60,
        )
        if (rc != 0) throw EngineException(
            L10n.t("cmp.err.renderFail", target, "", rc, out.trim().lineSequence().firstOrNull() ?: L10n.t("cmp.err.noOutput")),
        )
        out
    }

    /**
     * confidence gen <项目>：生成置信度快照（confidence.json）——代码图谱热力图的**数据源**。
     * 二次验证抓到：全工程只跑 render index --confidence、从不生成快照；快照缺席时引擎只出
     * 纯结构图（回执自己写明「无置信度数据——本页只呈现结构」）。
     */
    suspend fun confidenceGen(project: String): String = withContext(Dispatchers.IO) {
        val (rc, out) = EngineLocator.runMerged(bin, listOf("dendro", "gen", project, "--format", "text"), 300)
        if (rc == EngineLocator.STOPPED_RC) throw EngineStoppedException()
        if (rc != 0) throw EngineException(
            L10n.t("err.exitCode", rc) + "：" + (out.trim().lineSequence().firstOrNull { it.isNotBlank() } ?: L10n.t("cmp.err.noOutput")),
        )
        out
    }

    // ── 置信度体检 / 补丁体检（mac GraphScene.swift:32-68 同形态；形状以真机实测锚定，
    //    fixtures/confidence/ 三份 JSON 即本机引擎真跑落盘）──

    /** graph confidence <项目> --json：六维度 + findings（mac loadConfidence 对位，300s 预算同款）。 */
    suspend fun graphConfidence(project: String): ConfidenceReport =
        call(ConfidenceReport.serializer(), listOf("dendro", "check", project), 300)

    /**
     * graph confidence <项目> --llm：出的是纯文本提示词（直接可喂模型），不是 JSON——
     * 不走 call()（会附加 --json）。stdout/stderr 分流：提示词要进剪贴板，引擎写在
     * stderr 的迁移提示等杂音不得混入；失败原因取 stderr 首个非空行。mac confidencePrompt 对位。
     */
    suspend fun graphConfidencePrompt(project: String): String =
        withContext(Dispatchers.IO) {
            val (rc, out, err) = EngineLocator.runSplit(bin, listOf("dendro", "check", project, "--llm"), 300)
            if (rc != 0) throw EngineException(
                L10n.t("cmp.err.renderConfFail", project, rc,
                    err.trim().lineSequence().firstOrNull { it.isNotBlank() }
                        ?: out.trim().lineSequence().firstOrNull() ?: L10n.t("cmp.err.noOutput")),
            )
            out
        }

    /**
     * graph patchconf <项目> --patch <diff文件> --json（Layer 1）：diff 文本写临时文件、
     * 跑完即删（mac GraphScene.swift:44-50 同形态）。
     */
    suspend fun patchConfidence(project: String, diffText: String): PatchConfidence =
        withContext(Dispatchers.IO) {
            val tmp = kotlin.io.path.createTempFile(prefix = "canopy-patch-", suffix = ".diff").toFile()
            try {
                tmp.writeText(diffText)
                call(PatchConfidence.serializer(), listOf("dendro", "patch", project, "--patch", tmp.absolutePath), 300)
            } finally {
                tmp.delete()
            }
        }

    /**
     * graph patchconf --merge <alg> <agent> --json（Layer 3 终稿）：两份 JSON 写临时文件、
     * 跑完即删（mac mergePatch 对位；algorithm = Layer1 原样回传，agent = 人工裁决条目）。
     *
     * 【编码器口径】回传的 algorithm 必须保留 signals 里的 null 键（S4/S7 = 分母 0 的
     * 披露事实）——contractJson 的 explicitNulls=false 会把 Map 里的 null 值丢掉，
     * 这里用 mergeRoundTripJson 忠实往返（缺省值也照发，投影不重写字段清单）。
     */
    suspend fun mergePatchConfidence(algorithm: PatchConfidence, agent: AgentPayload): MergedConfidence =
        withContext(Dispatchers.IO) {
            val algFile = kotlin.io.path.createTempFile(prefix = "dd-alg-", suffix = ".json").toFile()
            val agentFile = kotlin.io.path.createTempFile(prefix = "dd-agent-", suffix = ".json").toFile()
            try {
                algFile.writeText(mergeRoundTripJson.encodeToString(PatchConfidence.serializer(), algorithm))
                agentFile.writeText(mergeRoundTripJson.encodeToString(AgentPayload.serializer(), agent))
                call(
                    MergedConfidence.serializer(),
                    listOf("dendro", "merge", algFile.absolutePath, agentFile.absolutePath),
                    120,
                )
            } finally {
                algFile.delete()
                agentFile.delete()
            }
        }
}

// ── git op 的命令行（纯函数，判据见 GitOpArgsTest）──

/**
 * `cambium git <op> <project> [--message M] [--paths a,b]`。
 * 选文件提交：[paths] 非空才带 `--paths`（引擎侧：paths 非空 = 只暂存并提交这些路径，空 = `add -A` 全量）。
 * **调用前先用 [gitOpPathsProblem] 过滤**：引擎的 `--paths` 是逗号分隔，文件名里带英文逗号的路径表达不出来。
 * 传了 [paths] 却全是空白 = 直接拒：滤成空串发过去，引擎那边等同于「没给 paths」，整仓提交就悄悄发生了。
 */
internal fun gitOpArgs(op: String, project: String, message: String?, paths: List<String> = emptyList()): List<String> {
    val args = mutableListOf("git", op, project)
    if (!message.isNullOrBlank()) args += listOf("--message", message)
    val clean = paths.map { it.trim() }.filter { it.isNotEmpty() }
    check(paths.isEmpty() || clean.isNotEmpty()) { "git $op：选文件提交的路径全是空白，拒绝退化成整仓提交" }
    if (clean.isNotEmpty()) args += listOf("--paths", clean.joinToString(","))
    return args
}

/** 勾选路径里第一个无法经 CLI `--paths` 表达的（含英文逗号）；都能表达 = null。 */
internal fun gitOpPathsProblem(paths: List<String>): String? = paths.firstOrNull { it.contains(',') }

/** `velocity --json` 的两种形状：带 results 的是多项目信封，否则是单项目裸对象。 */
internal fun parseVelocity(raw: String): List<VelocityReport> {
    val tree = contractJson.parseToJsonElement(raw)
    return if (tree is kotlinx.serialization.json.JsonObject && tree.containsKey("results")) {
        contractJson.decodeFromJsonElement(VelocityReports.serializer(), tree).results
    } else {
        listOf(contractJson.decodeFromJsonElement(VelocityReport.serializer(), tree))
    }
}
