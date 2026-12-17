package canopy.ui

import canopy.engine.DocChange
import canopy.engine.UpdateReceipt
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

/** 深更新 agent 的文件/区域清单只从引擎计划派生，避免客户端维护第二份文档白名单。 */
internal fun deepUpdateAgentPrompt(plan: UpdateReceipt): String {
    val shape = plan.docs.joinToString(",\n") { doc ->
        val regions = deepUpdateRegions(doc)
        val fields = regions.joinToString(", ") { "\"$it\":\"...\"" }
        "    ${JsonPrimitive(doc.file)}: {$fields}"
    }
    val planJson = Json.encodeToString(UpdateReceipt.serializer(), plan)
    return buildString {
        append("你是 Canopy 深度更新文档 agent。基于引擎给出的深更新计划，为每个计划文件生成托管区域正文。")
        append("缺失文件也会由引擎直接创建；created=true 表示这是初始文档，必须生成完整可用的区域内容。\n")
        append("只输出一个 JSON 对象，不要 Markdown、不要解释、不要调用写工具。形状：\n")
        append("{\"files\":{\n$shape\n  }}\n\n")
        append("必须覆盖引擎计划中的每个文件与区域；用户手写内容、文件清单、模板、备份与写入由引擎负责。")
        append("preview 是引擎给出的规则草稿，可在其基础上 refinement，但不要改变托管区域结构。\n\n")
        append("引擎计划：\n")
        append(planJson)
    }
}

/** agent prompt 的纯函数判据锚点：区域顺序与 README/agent 文档分工只有这一份。 */
internal fun deepUpdateRegions(doc: DocChange): List<String> =
    if (doc.file.equals("README.md", ignoreCase = true)) {
        listOf("overview", "progress", "history")
    } else {
        listOf("overview", "architecture", "commands", "progress")
    }
