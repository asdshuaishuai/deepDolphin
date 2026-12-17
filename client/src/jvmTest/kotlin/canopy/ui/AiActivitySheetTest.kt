package canopy.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import canopy.ai.AiEvent
import canopy.ai.AiEventKind
import canopy.ai.AiOperationKind
import canopy.ai.AiOperationStatus
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class AiActivitySheetTest {
    private lateinit var model: AppModel

    @BeforeTest
    fun prepare() {
        L10n.applyLanguage(AppLanguage.ZH_CN)
        model = AppModel("stub-nonexistent")
        val id = model.aiOperations.begin(AiOperationKind.DEEP_UPDATE, "repo", "深度更新 · repo")
        model.aiOperations.record(id, AiEvent(AiEventKind.PROGRESS, "正在生成文档"))
        model.aiOperations.finish(id, AiOperationStatus.SUCCEEDED, "完成")
    }

    @AfterTest
    fun cleanup() {
        model.stop()
    }

    @Test
    fun showsReadOnlyOperationHistory() = runComposeUiTest {
        setContent { AiActivitySheet(model, present = true) }
        onNodeWithText("AI 操作日志").assertExists()
        onNodeWithText("深度更新 · repo").assertExists().performClick()
        onNodeWithText("完成").assertExists()
        onNodeWithText("正在生成文档").assertExists()
        onNode(hasSetTextAction()).assertDoesNotExist()
    }
}
