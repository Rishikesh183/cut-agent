package com.cutagent.editor.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.cutagent.editor.motion.MotionConfig
import com.cutagent.editor.motion.PressDesign
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w360dp-h780dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThumbnailUiTest {
    @get:Rule val compose=createComposeRule()

    @Test fun thumbnailOpensEditableToolsAndDoesNotSaveWithoutProof() {
        val cover=PressDesign(layout="split",ratio="16:9",headline="Miller",accent="Stays",photo="Use a batting portrait")
        // Empty config exercises the disconnected state without contacting a PC.
        compose.setContent {
            MaterialTheme(colorScheme=darkColorScheme(primary=Lime,onPrimary=Ink,surface=Panel)) {
                Column {ThumbnailCard("test",cover,MotionConfig())}
            }
        }
        compose.onNodeWithText("Edit or save thumbnail").performClick()
        compose.onNodeWithText("Save JPG").assertIsNotEnabled()
        compose.onNodeWithText("Miller").assertExists()
        compose.onNodeWithText("Photo").performScrollTo().performClick()
        compose.onNodeWithText("Add photo").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Design").performScrollTo().performClick()
        compose.onNodeWithText("4:5").performScrollTo().performClick()
        compose.onNodeWithText("4:5").assertIsSelected()
        for(key in listOf("Breaking","Statement","Announcement","Report","Alternate","Squad")) {
            compose.onNodeWithText(key).performScrollTo().performClick()
            compose.onNodeWithText(key).assertIsSelected()
        }
        compose.onNodeWithText("Copy").performScrollTo().performClick()
        compose.onNodeWithText("Players · one per line").performScrollTo().assertIsDisplayed()
    }
}
