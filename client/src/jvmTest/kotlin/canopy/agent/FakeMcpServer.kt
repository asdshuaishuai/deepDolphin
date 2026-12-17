package canopy.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** 跨平台假 MCP 服务器：由测试用当前 JVM 启动，不依赖 shell/Python。 */
object FakeMcpServer {
    @JvmStatic
    fun main(args: Array<String>) {
        val reader = System.`in`.bufferedReader(Charsets.UTF_8)
        val writer = System.out.bufferedWriter(Charsets.UTF_8)
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isBlank()) continue
            val request = Json.parseToJsonElement(line).jsonObject
            val id = request["id"]
            val method = request["method"]?.jsonPrimitive?.content ?: continue
            if (method.startsWith("notifications/")) continue
            val result = when (method) {
                "initialize" -> buildJsonObject {
                    put("protocolVersion", "2024-11-05")
                    put("capabilities", buildJsonObject { put("tools", buildJsonObject { }) })
                    put("serverInfo", buildJsonObject { put("name", "fake"); put("version", "1") })
                }
                "tools/list" -> buildJsonObject {
                    put("tools", buildJsonArray {
                        add(buildJsonObject {
                            put("name", "get_group_context")
                            put("description", "fake group context")
                            put("inputSchema", buildJsonObject {
                                put("type", "object")
                                put("properties", buildJsonObject { })
                                put("required", buildJsonArray { })
                            })
                        })
                    })
                }
                "tools/call" -> buildJsonObject {
                    put("content", buildJsonArray {
                        add(buildJsonObject { put("type", "text"); put("text", "fake context") })
                    })
                    put("isError", false)
                }
                else -> buildJsonObject { }
            }
            if (id != null) {
                writer.write(buildJsonObject {
                    put("jsonrpc", "2.0")
                    put("id", id)
                    put("result", result)
                }.toString())
                writer.newLine()
                writer.flush()
            }
        }
    }
}
