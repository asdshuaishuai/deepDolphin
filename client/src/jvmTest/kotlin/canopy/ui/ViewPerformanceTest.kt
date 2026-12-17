package canopy.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import canopy.engine.Branch
import canopy.engine.DocContent
import canopy.engine.JournalEntryRecord
import canopy.engine.Milestone
import canopy.engine.Project
import canopy.engine.UpdateReceipt
import canopy.engine.DocChange
import kotlin.math.abs
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 里程碑表单与详情页集合的性能 / 最小窗口布局判据。 */
@OptIn(ExperimentalTestApi::class)
class ViewPerformanceTest {

    @BeforeTest
    fun pinZh() {
        L10n.applyLanguage(AppLanguage.ZH_CN)
    }

    @Composable
    private fun TestTheme(content: @Composable () -> Unit) {
        MaterialTheme(
            colorScheme = fluentColorScheme(),
            typography = FluentTypography,
            shapes = FluentShapes,
        ) { content() }
    }

    @Test
    fun milestoneFormValidationPrefersProjectThenName() {
        assertEquals(DashMilestoneScope.FormIssue.Project, DashMilestoneScope.formIssue("", ""))
        assertEquals(DashMilestoneScope.FormIssue.Project, DashMilestoneScope.formIssue("   ", "milestone"))
        assertEquals(DashMilestoneScope.FormIssue.Name, DashMilestoneScope.formIssue("repo", "  "))
        assertNull(DashMilestoneScope.formIssue("repo", "milestone"))
    }

    @Test
    fun detailKeysUseStableIdentityAndSeparateNamespaces() {
        val milestone = Milestone(projectId = "p", name = "m")
        assertEquals("detail-milestone:p/m", ProjectDetailKeys.milestone(milestone))
        assertEquals(
            ProjectDetailKeys.milestone(milestone),
            ProjectDetailKeys.milestone(milestone.copy(status = "done")),
            "状态变化不能换掉里程碑的 lazy key",
        )
        val branch = Branch(name = "main", head = "aaa")
        assertEquals("branch:main", ProjectDetailKeys.branch(branch))
        val journal = JournalEntryRecord(id = "j1", at = "t1", branch = "main", mode = "shallow", summary = "s")
        assertEquals("journal:id:j1", ProjectDetailKeys.journal(journal, 0))
        assertEquals(ProjectDetailKeys.journal(journal, 0), ProjectDetailKeys.journal(journal, 99))
        assertNotEquals(ProjectDetailKeys.branch(branch), ProjectDetailKeys.doc(branch.name))
        assertNotEquals(ProjectDetailKeys.doc("same"), ProjectDetailKeys.updateDoc("same"))
    }

    @Test
    fun milestoneGroupsComposeOnlyVisibleRows() = runComposeUiTest {
        val milestones = (0 until 1000).map {
            Milestone(projectId = "p", projectName = "repo", name = "Milestone $it", status = "open")
        }
        setContent {
            TestTheme {
                ScrollLazyColumn(Modifier.width(730.dp).height(640.dp)) {
                    milestoneGroupItems(
                        groups = listOf(MilestoneGroup("p", "repo", milestones)),
                        projectFilter = null,
                        scopedCount = milestones.size,
                        shownCount = milestones.size,
                        busy = false,
                        onOnlyProject = {},
                        onDone = {},
                        onReopen = {},
                        onDrop = {},
                        onRemove = {},
                        onOpenProject = {},
                    )
                }
            }
        }
        onNodeWithText("Milestone 0").assertExists()
        onNodeWithText("Milestone 500").assertDoesNotExist()
        onNode(hasScrollAction()).performScrollToIndex(1000)
        waitForIdle()
        onNodeWithText("Milestone 999").assertExists()
        onNodeWithText("Milestone 0").assertDoesNotExist()
    }

    @Test
    fun detailMilestonesComposeOnlyVisibleRows() = runComposeUiTest {
        val model = AppModel("unused")
        val milestones = (0 until 1000).map {
            Milestone(projectId = "p", projectName = "repo", name = "Detail milestone $it", status = "open")
        }
        setContent {
            TestTheme {
                ScrollLazyColumn(Modifier.width(730.dp).height(640.dp)) {
                    detailMilestoneItems(model, milestones)
                }
            }
        }
        onNodeWithText("Detail milestone 0").assertExists()
        onNodeWithText("Detail milestone 500").assertDoesNotExist()
        onNode(hasScrollAction()).performScrollToIndex(1000)
        waitForIdle()
        onNodeWithText("Detail milestone 999").assertExists()
        onNodeWithText("Detail milestone 0").assertDoesNotExist()
    }

    @Test
    fun branchesComposeOnlyVisibleRows() = runComposeUiTest {
        val project = Project(
            name = "repo",
            branches = (0 until 1000).map {
                Branch(name = "branch-$it", status = "active", statusLabel = "active", summary = "summary")
            },
        )
        setContent {
            TestTheme {
                ScrollLazyColumn(Modifier.width(730.dp).height(640.dp)) { branchSectionItems(project) }
            }
        }
        onNodeWithText("branch-0").assertExists()
        onNodeWithText("branch-500").assertDoesNotExist()
        onNode(hasScrollAction()).performScrollToIndex(1000)
        waitForIdle()
        onNodeWithText("branch-999").assertExists()
        onNodeWithText("branch-0").assertDoesNotExist()
    }

    @Test
    fun journalComposeOnlyVisibleRows() = runComposeUiTest {
        val project = Project(
            name = "repo",
            journal = (0 until 1000).map {
                JournalEntryRecord(
                    id = "j-$it",
                    branch = "main",
                    mode = "shallow",
                    summary = "Journal $it",
                    commitCount = 1,
                    commitCountScope = "new",
                )
            },
        )
        setContent {
            TestTheme {
                ScrollLazyColumn(Modifier.width(730.dp).height(640.dp)) { journalSectionItems(project) }
            }
        }
        onNodeWithText("Journal 0").assertExists()
        onNodeWithText("Journal 500").assertDoesNotExist()
        onNode(hasScrollAction()).performScrollToIndex(1000)
        waitForIdle()
        onNodeWithText("Journal 999").assertExists()
        onNodeWithText("Journal 0").assertDoesNotExist()
    }

    @Test
    fun managedDocsComposeOnlyVisibleCards() = runComposeUiTest {
        val docs = (0 until 1000).map { DocContent(project = "repo", file = "doc-$it.md", content = "body") }
        setContent {
            TestTheme {
                ScrollLazyColumn(Modifier.width(730.dp).height(640.dp)) { managedDocItems(docs, emptyList()) }
            }
        }
        onNodeWithText("doc-0.md").assertExists()
        onNodeWithText("doc-500.md").assertDoesNotExist()
        onNode(hasScrollAction()).performScrollToIndex(999)
        waitForIdle()
        onNodeWithText("doc-999.md").assertExists()
        onNodeWithText("doc-0.md").assertDoesNotExist()
    }

    @Test
    fun updateReceiptDocsComposeOnlyVisibleRows() = runComposeUiTest {
        val receipt = UpdateReceipt(
            project = "repo",
            mode = "update",
            docs = (0 until 1000).map { DocChange(file = "receipt-$it.md", changed = true) },
        )
        setContent {
            TestTheme {
                ScrollLazyColumn(Modifier.width(730.dp).height(640.dp)) { updateReceiptItems(receipt) }
            }
        }
        onNodeWithText("receipt-0.md").assertExists()
        onNodeWithText("receipt-500.md").assertDoesNotExist()
        onNode(hasScrollAction()).performScrollToIndex(1000)
        waitForIdle()
        onNodeWithText("receipt-999.md").assertExists()
        onNodeWithText("receipt-0.md").assertDoesNotExist()
    }

    @Test
    fun milestoneSheetAt960x640WrapsFieldsAndKeepsCreateButtonFixed() = runComposeUiTest {
        var project by mutableStateOf("")
        var name by mutableStateOf("")
        var issue by mutableStateOf<DashMilestoneScope.FormIssue?>(null)
        val createText = L10n.t("ms.form.create")
        setContent {
            TestTheme {
                Box(Modifier.width(960.dp).height(640.dp), contentAlignment = Alignment.Center) {
                    MilestoneFormContent(
                        projects = emptyList(),
                        project = project,
                        name = name,
                        tag = "",
                        date = "",
                        description = "",
                        error = when (issue) {
                            DashMilestoneScope.FormIssue.Project -> L10n.t("cmp.ms.errProject")
                            DashMilestoneScope.FormIssue.Name -> L10n.t("cmp.ms.errName")
                            null -> null
                        },
                        busy = false,
                        onProject = { project = it },
                        onName = { name = it },
                        onTag = {},
                        onDate = {},
                        onDescription = {},
                        onCreate = { issue = DashMilestoneScope.formIssue(project, name) },
                        onDismiss = {},
                        modifier = Modifier.width(640.dp).height(560.dp),
                    )
                }
            }
        }
        val create = onNode(hasText(createText) and hasClickAction())
        val before = create.fetchSemanticsNode().boundsInRoot
        create.performClick()
        waitForIdle()
        val after = create.fetchSemanticsNode().boundsInRoot
        onNodeWithText(L10n.t("cmp.ms.errProject")).assertExists()
        assertEquals(before, after, "校验行出现后创建按钮不能上下跳动")
        val root = onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(after.top >= root.top && after.bottom <= root.bottom, "960×640 下创建按钮必须仍在视口内")

        val fields = onAllNodes(hasSetTextAction())
        val tagTop = fields[1].fetchSemanticsNode().boundsInRoot.top
        val dateTop = fields[2].fetchSemanticsNode().boundsInRoot.top
        assertTrue(abs(tagTop - dateTop) < 0.5f, "640dp 弹层内标签与日期应并排成两列")
    }

    @Test
    fun milestoneSheetNarrowsToStackedFieldsWithoutLosingActions() = runComposeUiTest {
        setContent {
            TestTheme {
                Box(Modifier.width(960.dp).height(640.dp), contentAlignment = Alignment.Center) {
                    MilestoneFormContent(
                        projects = emptyList(),
                        project = "",
                        name = "",
                        tag = "",
                        date = "",
                        description = "",
                        error = null,
                        busy = false,
                        onProject = {},
                        onName = {},
                        onTag = {},
                        onDate = {},
                        onDescription = {},
                        onCreate = {},
                        onDismiss = {},
                        modifier = Modifier.width(400.dp).height(560.dp),
                    )
                }
            }
        }
        val fields = onAllNodes(hasSetTextAction())
        val nameTop = fields[0].fetchSemanticsNode().boundsInRoot.top
        val tagTop = fields[1].fetchSemanticsNode().boundsInRoot.top
        assertTrue(tagTop > nameTop, "窄弹层应把字段落成单列，而不是横向挤出")
        onNode(hasText(L10n.t("ms.form.create")) and hasClickAction()).assertExists()
        onNode(hasText(L10n.t("common.cancel")) and hasClickAction()).assertExists()
    }
}
