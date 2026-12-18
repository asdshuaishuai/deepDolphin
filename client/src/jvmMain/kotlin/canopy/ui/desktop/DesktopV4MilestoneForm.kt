// DesktopV4MilestoneForm.kt —— v0.4 里程碑新建对话框（D4 令牌外观）。
// 校验口径复用 DashMilestoneScope.formIssue；字段与写入仍走现有 AppModel.milestoneAdd，不新增第二套表单规则。

package canopy.ui.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import canopy.engine.Project
import canopy.ui.FluentDropdown
import canopy.ui.FluentIcon
import canopy.ui.IconBox
import canopy.ui.L10n
import canopy.ui.Palette
import canopy.ui.Radius
import canopy.ui.Space
import canopy.ui.Type
import androidx.compose.foundation.background

@Composable
fun DesktopMilestoneForm(
    projects: List<Project>,
    project: String,
    name: String,
    tag: String,
    date: String,
    description: String,
    error: String?,
    busy: Boolean,
    onProject: (String) -> Unit,
    onName: (String) -> Unit,
    onTag: (String) -> Unit,
    onDate: (String) -> Unit,
    onDescription: (String) -> Unit,
    onCreate: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(
                    width = 32.dp,
                    height = 32.dp,
                ).clip(RoundedCornerShape(Radius.control)).background(Palette.Accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) { IconBox(FluentIcon.Target, size = 18.dp, tint = Palette.AccentText) }
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(L10n.t("ms.new"), style = Type.title)
                Text(L10n.t("ms.empty.hint"), style = Type.micro, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            D4ToolButton(FluentIcon.Dismiss, onClick = onDismiss, enabled = !busy, description = L10n.t("common.close"))
        }
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            FormLabel(L10n.t("ms.form.project"))
            FluentDropdown(
                options = projects.map { it.name to it.name },
                selectedKey = project.ifBlank { null },
                placeholder = L10n.t("cmp.form.selectProject"),
                onSelect = onProject,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
            )
            FormLabel(L10n.t("ms.form.name"))
            D4TextField(
                value = name,
                onValueChange = onName,
                modifier = Modifier.fillMaxWidth(),
                placeholder = L10n.t("ms.form.name"),
                enabled = !busy,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Column(Modifier.weight(1f)) {
                    FormLabel(L10n.t("cmp.ms.dateOptional"))
                    D4TextField(date, onDate, Modifier.fillMaxWidth(), placeholder = "yyyy-MM-dd", enabled = !busy)
                }
                Column(Modifier.weight(1f)) {
                    FormLabel(L10n.t("cmp.ms.tagOptional"))
                    D4TextField(tag, onTag, Modifier.fillMaxWidth(), placeholder = "v1.0", enabled = !busy)
                }
            }
            FormLabel(L10n.t("cmp.ms.descOptional"))
            D4TextField(
                value = description,
                onValueChange = onDescription,
                modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp),
                placeholder = L10n.t("cmp.ms.descOptional"),
                enabled = !busy,
                singleLine = false,
            )
        }
        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.CenterStart) {
            val status = error ?: if (busy) L10n.t("cmp.scan.busy") else null
            status?.let {
                Text(
                    it, style = Type.label,
                    color = if (error != null) Palette.RedText else Palette.TextSecondary,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            D4MiniButton(L10n.t("common.cancel"), onDismiss, enabled = !busy)
            D4PrimaryButton(L10n.t("ms.form.create"), onCreate, enabled = !busy, icon = FluentIcon.Add)
        }
    }
}

@Composable
private fun FormLabel(text: String) {
    Text(text, style = Type.micro, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
