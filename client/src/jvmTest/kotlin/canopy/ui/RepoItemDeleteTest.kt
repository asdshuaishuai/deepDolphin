package canopy

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import canopy.ui.AppLanguage
import canopy.ui.AppModel
import canopy.ui.L10n
import canopy.ui.askRemoveProjectConfirm
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class RepoItemDeleteTest {
    @BeforeTest
    fun pinZh() {
        L10n.applyLanguage(AppLanguage.ZH_CN)
    }

    @Test
    fun deleteButtonRemovesWithoutOpeningRepository() = runComposeUiTest {
        var opened = 0
        var removed = 0
        setContent {
            RepoItem(
                label = "broken repo",
                status = null,
                dirtyCount = null,
                unreadable = true,
                selected = false,
                onDelete = { removed++ },
            ) { opened++ }
        }
        onNodeWithContentDescription(L10n.t("cmp.repo.remove")).performClick()
        assertEquals(1, removed)
        assertEquals(0, opened, "删除按钮不能同时触发仓库行点击")
    }

    @Test
    fun removalRequiresConfirmationAndCancellationDoesNothing() {
        val model = AppModel("stub-nonexistent")
        try {
            model.askRemoveProjectConfirm("broken")
            val request = model.confirm.value
            assertEquals(L10n.t("cmp.repo.confirmRemove"), request?.title)
            assertTrue(request?.body?.contains("不会删除磁盘") == true)
            assertEquals(L10n.t("cmp.repo.remove"), request?.confirmLabel)
            model.resolveConfirm(false)
            assertNull(model.confirm.value)
        } finally {
            model.stop()
        }
    }

    @Test
    fun deleteButtonCanBeOmittedForReadOnlyRows() = runComposeUiTest {
        setContent {
            RepoItem("read only", null, null, false, false) {}
        }
        onNodeWithContentDescription(L10n.t("cmp.repo.remove")).assertDoesNotExist()
    }
}
