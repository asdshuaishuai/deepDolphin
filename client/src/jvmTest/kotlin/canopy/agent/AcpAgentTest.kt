// AcpAgentTest.kt —— ACP 单列表 / 握手解析 / 权限策略的纯函数判据。

package canopy.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import canopy.ai.AcpAgentBackend
import canopy.ai.AgentTask
import canopy.ai.AiEventSink
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AcpAgentTest {
    private fun info(
        id: String,
        name: String = id,
        status: AcpStatus = AcpStatus.READY,
        detail: String = "ok",
    ) = AcpAgentInfo(id, name, "desc", "/usr/bin/$id", "1.0", status, detail)

    @Test
    fun rackAlwaysStartsWithBuiltinDefaultAndDropsFakeBuiltins() {
        val rack = buildAgentRack(
            listOf(
                info("codex", "Codex"),
                info("builtin-hack", "Fake builtin"),
                info("claude-code", "Claude Code"),
                info("codex", "Codex duplicate"),
            ),
        )
        assertEquals(BUILTIN_AGENT_ID, rack.first().id)
        assertTrue(rack.first().builtin)
        assertTrue(rack.first().isDefault)
        assertEquals(listOf("builtin", "claude-code", "codex"), rack.map { it.id })
        assertFalse(rack.any { it.builtin && it.id != BUILTIN_AGENT_ID })
    }

    @Test
    fun selectedAgentFallsBackToBuiltinWhenMissingOrNotReady() {
        val rack = buildAgentRack(
            listOf(
                info("ready"),
                info("needs-login", status = AcpStatus.NEEDS_AUTH, detail = "auth required"),
                info("broken", status = AcpStatus.UNAVAILABLE, detail = "handshake failed"),
            ),
        )
        assertEquals("ready", resolveSelectedAgent(rack, "ready").id)
        assertEquals(BUILTIN_AGENT_ID, resolveSelectedAgent(rack, "missing").id)
        assertEquals(BUILTIN_AGENT_ID, resolveSelectedAgent(rack, "needs-login").id)
        assertEquals(BUILTIN_AGENT_ID, resolveSelectedAgent(rack, "broken").id)
        assertEquals(BUILTIN_AGENT_ID, resolveSelectedAgent(rack, null).id)
        assertTrue(rack.first { it.id == "needs-login" }.selectable.not())
        assertTrue(rack.first { it.id == "ready" }.selectable)
    }

    @Test
    fun legacySelectionOnlyMigratesToDetectedAcpAgent() {
        assertEquals("codex-acp", migrateLegacyAgentSelection("system", "codex", setOf("codex-acp")))
        assertEquals("codex-acp", migrateLegacyAgentSelection("auto", "codex", setOf("codex-acp")))
        assertEquals("claude-acp", migrateLegacyAgentSelection("system", "claude-code", setOf("claude-acp")))
        assertEquals("qoder", migrateLegacyAgentSelection("system", "qoder", setOf("qoder")), "新 id 原样保留")
        assertEquals(BUILTIN_AGENT_ID, migrateLegacyAgentSelection("system", "codex", emptySet()))
        assertEquals(BUILTIN_AGENT_ID, migrateLegacyAgentSelection("koog", "codex", setOf("codex")))
        assertEquals(BUILTIN_AGENT_ID, migrateLegacyAgentSelection("system", BUILTIN_AGENT_ID, setOf(BUILTIN_AGENT_ID)))
    }

    @Test
    fun permissionOptionSelectionRespectsPolicy() {
        val options = listOf(
            AcpPermissionOption("allow-once", "Allow once", "allow_once"),
            AcpPermissionOption("reject-once", "Reject", "reject_once"),
        )
        assertEquals("reject-once", choosePermissionOption(options, AcpPermissionMode.READ_ONLY))
        assertEquals("allow-once", choosePermissionOption(options, AcpPermissionMode.ALLOW_WRITES))
        assertNull(choosePermissionOption(options, AcpPermissionMode.ASK))
        // 只读策略没有 reject 选项时宁可取消，也绝不挑 allow。
        assertNull(choosePermissionOption(options.filter { it.kind == "allow_once" }, AcpPermissionMode.READ_ONLY))
        // 允许写策略只认 allow 选项。
        assertEquals(
            "allow-always",
            choosePermissionOption(listOf(AcpPermissionOption("allow-always", "Always", "allow_always")), AcpPermissionMode.ALLOW_WRITES),
        )
        assertNull(choosePermissionOption(emptyList(), AcpPermissionMode.ALLOW_WRITES))
    }

    @Test
    fun permissionModeWireRoundTripsAndDefaultsReadOnly() {
        AcpPermissionMode.entries.forEach { mode ->
            assertEquals(mode, AcpPermissionMode.fromWire(mode.wire))
        }
        assertEquals(AcpPermissionMode.READ_ONLY, AcpPermissionMode.fromWire(null))
        assertEquals(AcpPermissionMode.READ_ONLY, AcpPermissionMode.fromWire("bogus"))
    }

    @Test
    fun initializeResultParsesOptionalFieldsWithoutGuessing() {
        val withAuth = Json.parseToJsonElement(
            """{"protocolVersion":1,"agentInfo":{"name":"Claude","version":"2.1"},"authMethods":[{"id":"login","name":"Login"}]}"""
        ).jsonObject
        val parsed = AcpInitializeInfo.parse(withAuth)
        assertEquals("Claude", parsed.name)
        assertEquals("2.1", parsed.version)
        assertEquals(1, parsed.protocolVersion)
        assertEquals(listOf("login"), parsed.authMethods)

        val sparse = AcpInitializeInfo.parse(JsonObject(emptyMap()))
        assertEquals("", sparse.name)
        assertEquals("", sparse.version)
        assertNull(sparse.protocolVersion)
        assertTrue(sparse.authMethods.isEmpty())
    }

    @Test
    fun sessionErrorClassifiesAuthVersusOther() {
        val auth = Json.parseToJsonElement("""{"code":-32000,"message":"Authentication required"}""")
        assertEquals(AcpStatus.NEEDS_AUTH, sessionErrorStatus(auth).first)
        val login = Json.parseToJsonElement("""{"code":-32001,"message":"Please sign in first"}""")
        assertEquals(AcpStatus.NEEDS_AUTH, sessionErrorStatus(login).first)
        val broken = Json.parseToJsonElement("""{"code":-32602,"message":"Invalid params"}""")
        assertEquals(AcpStatus.UNAVAILABLE, sessionErrorStatus(broken).first)
        assertEquals(AcpStatus.UNAVAILABLE, sessionErrorStatus(null).first)
    }

    @Test
    fun handshakeRequiresSessionIdAndIsHonestAboutMissingResponses() {
        val spec = ACP_AGENT_SPECS.first()
        val init = AcpInitializeInfo("Claude", "1.2", emptyList(), 1)
        val ready = handshakeInfo(spec, "/bin/x", init, null, JsonObject(mapOf("sessionId" to kotlinx.serialization.json.JsonPrimitive("s1"))), null)
        assertEquals(AcpStatus.READY, ready.status)
        val noSession = handshakeInfo(spec, "/bin/x", init, null, JsonObject(emptyMap()), null)
        assertNotNull(noSession.detail)
        assertTrue(noSession.status != AcpStatus.READY)
        val noInit = handshakeInfo(spec, "/bin/x", null, "initialize 无响应", null, null)
        assertEquals(AcpStatus.UNAVAILABLE, noInit.status)
        assertTrue(noInit.detail.contains("无响应"))
        val auth = handshakeInfo(
            spec, "/bin/x", init, null, null,
            Json.parseToJsonElement("""{"code":-32000,"message":"auth required"}"""),
        )
        assertEquals(AcpStatus.NEEDS_AUTH, auth.status)
    }

    @Test
    fun findAcpExecutableOnlyChecksConfiguredCommandNames() {
        val tmp = java.nio.file.Files.createTempDirectory("acp-test").toFile()
        try {
            val bin = java.io.File(tmp, "bin").apply { mkdirs() }
            val exe = java.io.File(bin, "codex-acp").apply { writeText("#!/bin/sh\n"); setExecutable(true) }
            val spec = AcpAgentSpec("codex", "Codex", "d", listOf("codex-acp"), emptyList(), "install")
            val found = findAcpExecutable(spec, env = mapOf("PATH" to bin.absolutePath), home = java.io.File(tmp, "home"))
            assertEquals(exe.absolutePath, found?.absolutePath)
            val missing = findAcpExecutable(
                spec.copy(commands = listOf("not-there")),
                env = mapOf("PATH" to bin.absolutePath),
                home = java.io.File(tmp, "home"),
            )
            assertNull(missing)
            // 非可执行文件不算检测到。
            exe.setExecutable(false)
            assertNull(findAcpExecutable(spec, env = mapOf("PATH" to bin.absolutePath), home = java.io.File(tmp, "home")))
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun discoveryIsEmptyWithoutExecutablesAndUsesInjectedProbe() {
        val tmp = java.nio.file.Files.createTempDirectory("acp-discover").toFile()
        try {
            val env = mapOf("PATH" to java.io.File(tmp, "empty").apply { mkdirs() }.absolutePath)
            val none = discoverAcpAgents(env = env, home = java.io.File(tmp, "home"))
            assertTrue(none.isEmpty())
            val bin = java.io.File(tmp, "bin").apply { mkdirs() }
            val exe = java.io.File(bin, "codex-acp").apply { writeText("#!/bin/sh\n"); setExecutable(true) }
            val spec = AcpAgentSpec("codex", "Codex", "d", listOf("codex-acp"), emptyList(), "install")
            val probed = discoverAcpAgents(
                env = mapOf("PATH" to bin.absolutePath),
                home = java.io.File(tmp, "home"),
                specs = listOf(spec),
                probe = { s, f -> info(s.id, s.displayName, AcpStatus.READY, "probed ${f.absolutePath}").copy(executablePath = f.absolutePath) },
            )
            assertEquals(1, probed.size)
            assertEquals(exe.absolutePath, probed.first().executablePath)
            assertTrue(probed.first().detail.endsWith("codex-acp"))
        } finally {
            tmp.deleteRecursively()
        }
    }

    private fun writeFakeAcp(dir: java.io.File): java.io.File {
        val script = java.io.File(dir, "fake-acp.py")
        script.writeText(
            """
            #!/usr/bin/env python3
            import sys, json, os
            log_path = None
            auth_required = False
            args = sys.argv[1:]
            if "--log" in args:
                log_path = args[args.index("--log") + 1]
            if "--auth" in args:
                auth_required = True
            def send(obj):
                sys.stdout.write(json.dumps(obj) + "\n")
                sys.stdout.flush()
            prompt_id = None
            for raw in sys.stdin:
                raw = raw.strip()
                if not raw:
                    continue
                msg = json.loads(raw)
                if msg.get("id") == 900:
                    if log_path:
                        with open(log_path, "w") as f:
                            f.write(json.dumps(msg))
                    if prompt_id is not None:
                        send({"jsonrpc": "2.0", "method": "session/update", "params": {
                            "sessionId": "sess-1",
                            "update": {"sessionUpdate": "agent_message_chunk", "content": {"type": "text", "text": "done"}},
                        }})
                        send({"jsonrpc": "2.0", "id": prompt_id, "result": {"stopReason": "end_turn"}})
                        prompt_id = None
                    continue
                method = msg.get("method")
                mid = msg.get("id")
                if method == "initialize":
                    send({"jsonrpc": "2.0", "id": mid, "result": {
                        "protocolVersion": 1,
                        "agentInfo": {"name": "FakeACP", "version": "0.9"},
                        "authMethods": [],
                    }})
                elif method == "session/new":
                    if auth_required:
                        send({"jsonrpc": "2.0", "id": mid, "error": {"code": -32000, "message": "auth required"}})
                    else:
                        send({"jsonrpc": "2.0", "id": mid, "result": {"sessionId": "sess-1"}})
                elif method == "session/prompt":
                    prompt_id = mid
                    send({"jsonrpc": "2.0", "method": "session/update", "params": {
                        "sessionId": "sess-1",
                        "update": {"sessionUpdate": "agent_message_chunk", "content": {"type": "text", "text": "Hello "}},
                    }})
                    send({"jsonrpc": "2.0", "id": 900, "method": "session/request_permission", "params": {
                        "sessionId": "sess-1",
                        "toolCall": {"title": "write file", "kind": "edit"},
                        "options": [
                            {"optionId": "allow-once", "name": "Allow once", "kind": "allow_once"},
                            {"optionId": "reject-once", "name": "Reject", "kind": "reject_once"},
                        ],
                    }})
                elif method in ("session/cancel",):
                    pass
            """.trimIndent() + "\n"
        )
        script.setExecutable(true)
        return script
    }

    @Test
    fun probePerformsRealHandshakeAndClassifiesAuthFailure() {
        val tmp = java.nio.file.Files.createTempDirectory("acp-fake").toFile()
        try {
            val script = writeFakeAcp(tmp)
            val spec = AcpAgentSpec("fake", "Fake", "d", listOf("fake-acp"), emptyList(), "install")
            val ready = probeAcpAgent(spec, script, cwd = tmp, timeoutMs = 5000)
            assertEquals(AcpStatus.READY, ready.status, ready.detail)
            assertEquals("0.9", ready.version)
            assertEquals("Fake", ready.displayName, "displayName 使用 spec 的展示名")
            val denied = probeAcpAgent(spec.copy(args = listOf("--auth")), script, cwd = tmp, timeoutMs = 5000)
            assertEquals(AcpStatus.NEEDS_AUTH, denied.status)
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun acpBackendStreamsUpdatesAndRejectsPermissionInReadOnly() = runBlocking {
        val tmp = java.nio.file.Files.createTempDirectory("acp-run").toFile()
        try {
            val script = writeFakeAcp(tmp)
            val log = java.io.File(tmp, "decision.json")
            val spec = AcpAgentSpec("fake", "Fake", "d", listOf("fake-acp"), listOf("--log", log.absolutePath), "install")
            val info = AcpAgentInfo("fake", "Fake", "d", script.absolutePath, "0.9", AcpStatus.READY, "ok")
            val backend = AcpAgentBackend("stub-nonexistent", spec, info, AcpPermissionMode.READ_ONLY)
            val events = mutableListOf<String>()
            val result = backend.runTyped(AgentTask(prompt = "say hi"), AiEventSink { e -> events += e.message })
            backend.close()
            assertNull(result.error, result.error)
            assertEquals("Hello done", events.filter { it == "Hello " || it == "done" }.joinToString(""))
            assertTrue(events.any { it.contains("write file") }, "权限请求应作为进度事件出现")
            val raw = log.readText()
            val outcome = Json.parseToJsonElement(raw).jsonObject["result"]!!.jsonObject["outcome"]!!.jsonObject
            assertEquals("selected", outcome["outcome"]!!.jsonPrimitive.content)
            assertEquals("reject-once", outcome["optionId"]!!.jsonPrimitive.content, "只读策略必须拒绝写入请求")
        } finally {
            tmp.deleteRecursively()
        }
    }


    @Test
    fun askModeBridgesPermissionRequestThroughCenter() = runBlocking {
        val tmp = java.nio.file.Files.createTempDirectory("acp-ask").toFile()
        try {
            val script = writeFakeAcp(tmp)
            val log = java.io.File(tmp, "decision.json")
            val spec = AcpAgentSpec("fake", "Fake", "d", listOf("fake-acp"), listOf("--log", log.absolutePath), "install")
            val info = AcpAgentInfo("fake", "Fake", "d", script.absolutePath, "0.9", AcpStatus.READY, "ok")
            val backend = AcpAgentBackend("stub-nonexistent", spec, info, AcpPermissionMode.ASK)
            val running = async {
                backend.runTyped(AgentTask(prompt = "say hi"), AiEventSink { })
            }
            withTimeout(5_000) {
                while (AcpPermissionCenter.pending.value == null) delay(20)
            }
            val pending = AcpPermissionCenter.pending.value!!
            assertEquals("Fake", pending.agentName)
            assertEquals("write file", pending.toolTitle)
            val allow = pending.allowOption()
            assertNotNull(allow)
            AcpPermissionCenter.respond(allow!!.optionId)
            val result = withTimeout(5_000) { running.await() }
            backend.close()
            assertNull(result.error, result.error)
            val outcome = Json.parseToJsonElement(log.readText()).jsonObject["result"]!!.jsonObject["outcome"]!!.jsonObject
            assertEquals("allow-once", outcome["optionId"]!!.jsonPrimitive.content, "界面允许一次应把 allow 选项回传给 ACP Agent")
            assertNull(AcpPermissionCenter.pending.value, "回应后清空待确认请求")
        } finally {
            AcpPermissionCenter.cancelPending()
            tmp.deleteRecursively()
        }
    }


    private fun writeExecutable(file: java.io.File, body: String = "#!/bin/sh\n") {
        file.parentFile?.mkdirs()
        file.writeText(body)
        file.setExecutable(true)
    }

    private fun fakeNpxPackage(root: java.io.File, pkg: String, version: String, binKey: String, binRel: String = "dist/index.js") {
        val dir = java.io.File(root, "node_modules/$pkg")
        dir.mkdirs()
        java.io.File(dir, "package.json").writeText(
            """{"name":"$pkg","version":"$version","bin":{"$binKey":"$binRel"}}"""
        )
        writeExecutable(java.io.File(dir, binRel))
        val binLink = java.io.File(root, "node_modules/.bin/$binKey")
        binLink.parentFile.mkdirs()
        // .bin 链接按 npx 布局指向包的 bin 目标。
        binLink.parentFile.mkdirs()
        java.nio.file.Files.createSymbolicLink(binLink.toPath(), java.io.File(dir, binRel).toPath())
    }

    @Test
    fun officialRegistrySnapshotIsCompleteAndMapsKeyAgents() {
        val reg = AcpRegistry.load()
        assertEquals("1.0.0", reg.version)
        assertEquals(46, reg.agents.size)
        val claude = assertNotNull(reg.byId("claude-acp"))
        assertEquals("Claude Agent", claude.name)
        assertEquals("@agentclientprotocol/claude-agent-acp", claude.npx?.packageName)
        assertEquals("0.118.1", claude.npx?.version)
        val codex = assertNotNull(reg.byId("codex-acp"))
        assertEquals("@agentclientprotocol/codex-acp", codex.npx?.packageName)
        val cline = assertNotNull(reg.byId("cline"))
        assertEquals(listOf("--acp"), cline.npx?.args)
        val qoder = assertNotNull(reg.byId("qoder"))
        assertEquals("@qoder-ai/qodercli", qoder.npx?.packageName)
        assertEquals(listOf("--acp"), qoder.npx?.args)
        val minimax = assertNotNull(reg.byId("minimax-code"))
        assertEquals(listOf("acp"), minimax.npx?.args)
        assertNotNull(reg.byId("pi-acp"))
        assertNotNull(reg.byId("opencode"))
        assertTrue(reg.byId("nonexistent") == null)
        assertTrue(claude.installHints(listOf("linux-x86_64")).any { it.contains("npx") })
        assertTrue(claude.installHints(listOf("linux-x86_64")).any { it.contains("linux-x86_64") })
    }

    @Test
    fun packageSpecAndPlatformMappingAreDeterministic() {
        assertEquals("@scope/pkg" to "1.2.3", AcpRegistry.splitPackageSpec("@scope/pkg@1.2.3"))
        assertEquals("pkg" to "2.0.0", AcpRegistry.splitPackageSpec("pkg@2.0.0"))
        assertEquals("fast-agent-acp" to "0.10.66", AcpRegistry.splitPackageSpec("fast-agent-acp==0.10.66"))
        assertEquals("@scope/pkg" to "", AcpRegistry.splitPackageSpec("@scope/pkg"))
        assertEquals(listOf("linux-x86_64", "linux-x86_64-musl"), hostPlatformKeys("Linux", "amd64"))
        assertEquals(listOf("linux-aarch64", "linux-aarch64-musl"), hostPlatformKeys("Linux", "aarch64"))
        assertEquals(listOf("darwin-aarch64"), hostPlatformKeys("Mac OS X", "arm64"))
        assertEquals(listOf("windows-x86_64"), hostPlatformKeys("Windows 11", "amd64"))
    }

    @Test
    fun resolvesCachedNpxPackageAndPathAliasesWithRegistryArgs() {
        val tmp = java.nio.file.Files.createTempDirectory("acp-resolve").toFile()
        try {
            val home = java.io.File(tmp, "home")
            val binDir = java.io.File(tmp, "bin").apply { mkdirs() }
            val env = mapOf("PATH" to binDir.absolutePath)
            // 模拟 npx 缓存中的 Claude 官方适配器
            val cache = java.io.File(home, ".npm/_npx/abc123")
            fakeNpxPackage(cache, "@agentclientprotocol/claude-agent-acp", "0.114.0", "claude-agent-acp")
            val claude = resolveAcpLaunch("claude-acp", env, home, extraPaths = emptyList(), registry = AcpRegistry.load(), platformKeys = listOf("linux-x86_64"))
            assertNotNull(claude, "应识别 npx 缓存里的 Claude ACP 适配器")
            assertEquals("npx 缓存", claude!!.source)
            assertEquals("0.114.0", claude.installedVersion)
            assertTrue(claude.executable.absolutePath.contains("claude-agent-acp"))
            assertTrue(claude.spec.args.isEmpty())

            // 本机命令别名：qodercli --acp / mcode acp / command-code acp
            val qoderBin = java.io.File(binDir, "qodercli").apply { writeExecutable(this) }
            val mcodeBin = java.io.File(binDir, "mcode").apply { writeExecutable(this) }
            val cmdBin = java.io.File(binDir, "command-code").apply { writeExecutable(this) }
            val qoder = resolveAcpLaunch("qoder", env, home, extraPaths = emptyList(), registry = AcpRegistry.load(), platformKeys = listOf("linux-x86_64"))
            assertEquals(qoderBin.canonicalPath, qoder?.executable?.canonicalPath)
            assertEquals(listOf("--acp"), qoder?.spec?.args)
            assertEquals("PATH", qoder?.source)
            val minimax = resolveAcpLaunch("minimax-code", env, home, extraPaths = emptyList(), registry = AcpRegistry.load(), platformKeys = listOf("linux-x86_64"))
            assertEquals(mcodeBin.canonicalPath, minimax?.executable?.canonicalPath)
            assertEquals(listOf("acp"), minimax?.spec?.args)
            val commandCode = resolveAcpLaunch("command-code", env, home, extraPaths = emptyList(), registry = AcpRegistry.load(), platformKeys = listOf("linux-x86_64"))
            assertEquals(cmdBin.canonicalPath, commandCode?.executable?.canonicalPath)
            assertEquals(listOf("acp"), commandCode?.spec?.args)
            assertNull(resolveAcpLaunch("gemini", env, home, extraPaths = emptyList(), registry = AcpRegistry.load(), platformKeys = listOf("linux-x86_64")), "未安装的注册表 Agent 不凭空出现")
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun registryDiscoveryFindsLocalCandidatesAndKeepsUnavailableReasons() {
        val tmp = java.nio.file.Files.createTempDirectory("acp-disc-reg").toFile()
        try {
            val home = java.io.File(tmp, "home")
            val binDir = java.io.File(tmp, "bin").apply { mkdirs() }
            val env = mapOf("PATH" to binDir.absolutePath)
            // 准备 qodercli / mcode / command-code 与 npx 缓存里的 claude 适配器
            writeExecutable(java.io.File(binDir, "qodercli"))
            writeExecutable(java.io.File(binDir, "mcode"))
            writeExecutable(java.io.File(binDir, "command-code"))
            val cache = java.io.File(home, ".npm/_npx/abc123")
            fakeNpxPackage(cache, "@agentclientprotocol/claude-agent-acp", "0.114.0", "claude-agent-acp")
            fakeNpxPackage(cache, "pi-acp", "0.0.35", "pi-acp")
            val probedIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            val found = discoverInstalledAcpAgents(
                env = env, home = home, registry = AcpRegistry.load(),
                extraPaths = emptyList(), platformKeys = listOf("linux-x86_64"),
                probe = { spec, exe ->
                    probedIds.add(spec.id)
                    if (spec.id == "pi-acp") {
                        AcpAgentInfo(spec.id, spec.displayName, spec.description, exe.absolutePath, "0.0.35", AcpStatus.UNAVAILABLE, "pi executable not found")
                    } else {
                        AcpAgentInfo(spec.id, spec.displayName, spec.description, exe.absolutePath, "1.0", AcpStatus.READY, "ok")
                    }
                },
            )
            assertEquals(listOf("claude-acp", "command-code", "minimax-code", "pi-acp", "qoder"), found.map { it.id }.sorted())
            assertEquals("npx 缓存", found.first { it.id == "claude-acp" }.source)
            assertTrue(probedIds.contains("command-code"), "注册表外但本机支持 ACP 的 CLI 也应被探测")
            assertEquals("pi executable not found", found.first { it.id == "pi-acp" }.detail)
            assertEquals(AcpStatus.UNAVAILABLE, found.first { it.id == "pi-acp" }.status)
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun authFailureCarriesAuthMethodHint() {
        val spec = ACP_AGENT_SPECS.first()
        val init = AcpInitializeInfo("Codex", "2.16.1", listOf("chatgpt"), 1, authNames = listOf("Login with ChatGPT"))
        val info = handshakeInfo(
            spec, "/bin/codex-acp", init, null, null,
            Json.parseToJsonElement("""{"code":-32000,"message":"Authentication required"}"""),
        )
        assertEquals(AcpStatus.NEEDS_AUTH, info.status)
        assertTrue(info.detail.contains("Authentication required"))
        assertTrue(info.detail.contains("Login with ChatGPT"), "需要登录时应带出 authMethods 提示")
    }

    @Test
    fun probeCapturesStderrWhenProcessExitsBeforeInitialize() {
        val tmp = java.nio.file.Files.createTempDirectory("acp-stderr").toFile()
        try {
            val script = java.io.File(tmp, "broken-agent")
            writeExecutable(script, "#!/bin/sh\necho 'Could not find the agent platform binary' >&2\nexit 1\n")
            val spec = AcpAgentSpec("broken", "Broken", "d", listOf("broken-agent"), emptyList(), "install")
            val info = probeAcpAgent(spec, script, cwd = tmp, timeoutMs = 3000)
            assertEquals(AcpStatus.UNAVAILABLE, info.status)
            assertTrue(info.detail.contains("Could not find the agent platform binary"), "失败原因应保留 stderr：${info.detail}")
        } finally {
            tmp.deleteRecursively()
        }
    }

}
