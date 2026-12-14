package com.example.zpi_android.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.zpi_android.ui.theme.ZpiandroidTheme
import org.junit.Rule

abstract class ScreenTest {
    @get:Rule val compose = createComposeRule()
    fun content(block: @Composable () -> Unit) = compose.setContent { ZpiandroidTheme(content = block) }
    fun text(value: String) = compose.onNodeWithText(value)
    fun reveal(value: String): SemanticsNodeInteraction {
        if (compose.onAllNodesWithText(value).fetchSemanticsNodes().isEmpty()) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(value))
        }
        return text(value).also { if (!it.isDisplayed()) it.performScrollTo() }
    }
    fun click(value: String) { reveal(value).performClick() }
    fun description(value: String) = compose.onNodeWithContentDescription(value)
    fun loading() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
}
