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
        assertEquals("codex", migrateLegacyAgentSelection("system", "codex", setOf("codex")))
        assertEquals("codex", migrateLegacyAgentSelection("auto", "codex", setOf("codex")))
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

}
