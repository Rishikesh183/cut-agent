package com.cutagent.editor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.cutagent.editor.motion.StyleCatalog
import com.cutagent.editor.motion.MotionScene
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w360dp-h760dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MotionStyleTest {
    @get:Rule val compose=createComposeRule()

    @Test fun `visual review opts in for the selected planner`() {
        var enabled by mutableStateOf(true)
        compose.setContent {MaterialTheme {
            var checked by remember {mutableStateOf(false)}
            VisualReviewChoice("codex",checked,enabled) {checked=it}
        }}
        compose.onNodeWithText("ChatGPT checks",substring=true).assertExists()
        compose.onNode(isToggleable()).assertIsOff().performClick().assertIsOn()
        compose.runOnIdle {enabled=false}
        compose.onNode(isToggleable()).assertIsNotEnabled()
    }

    @Test fun `editing a designed row keeps the chosen look and timing`() {
        val data=Json.parseToJsonElement("""{"look":"paper","cards":[{"name":"CSK","value":"53","at":2}]}""").jsonObject
        var patch=JsonObject(emptyMap())
        compose.setContent {MaterialTheme {
            SceneCard(MotionScene("x",0.0,5.0,"fullframe","creator-scene",data),listOf("creator-scene"),true) {patch=it}
        }}
        compose.onNodeWithContentDescription("Edit scene data").performClick()
        compose.onNodeWithText("Row 1 value").performTextReplacement("52/1")
        compose.onNodeWithText("Save changes").performClick()
        val updated=patch.getValue("data").jsonObject
        val row=updated.getValue("cards").jsonArray.first().jsonObject
        assertEquals("52/1",row.getValue("value").jsonPrimitive.content)
        assertEquals(2,row.getValue("at").jsonPrimitive.int)
        assertEquals("paper",updated.getValue("look").jsonPrimitive.content)
    }

    @Test fun `changing scores preserves the associated photo and cue`() {
        val data=Json.parseToJsonElement("""{"cards":[{"name":"A","value":"42","photo":"team_a","at":2},{"name":"B","value":"53"}]}""").jsonObject
        var patch=JsonObject(emptyMap())
        compose.setContent {MaterialTheme {
            SceneCard(MotionScene("x",0.0,5.0,"overlay","stage-duel",data),listOf("stage-duel"),true) {patch=it}
        }}
        compose.onNodeWithContentDescription("Edit scene data").performClick()
        compose.onNodeWithText("Left value").performTextReplacement("52/1")
        compose.onNodeWithText("Save changes").performClick()
        val cards=patch.getValue("data").jsonObject.getValue("cards").jsonArray
        assertEquals("52/1",cards[0].jsonObject.getValue("value").jsonPrimitive.content)
        assertEquals("team_a",cards[0].jsonObject.getValue("photo").jsonPrimitive.content)
        assertEquals(2,cards[0].jsonObject.getValue("at").jsonPrimitive.int)
        assertEquals(data.getValue("cards").jsonArray[1],cards[1])
    }

    @Test fun `old styles stay out of the menu and switching keeps pace`() {
        val catalog=StyleCatalog(listOf("half-screen","creator-graphics","match-desk","long-read","custom"),listOf("auto","measured","quick"))
        var style by mutableStateOf("half-screen")
        var pace by mutableStateOf("auto")
        compose.setContent {
            MaterialTheme(colorScheme=darkColorScheme()) {
                Box(Modifier.fillMaxWidth().padding(16.dp)) {
                    StyleControls(catalog,style,pace,true,{style=it},{pace=it})
                }
            }
        }
        compose.onNodeWithText("Half-screen").performClick()
        compose.onNodeWithText("Match desk").assertDoesNotExist()
        compose.onNodeWithText("Long read").assertDoesNotExist()
        compose.onNodeWithText("Custom").assertDoesNotExist()
        compose.onNodeWithText("Creator + graphics").performClick()
        compose.onNodeWithText("live camera card",substring=true).assertIsDisplayed()
        compose.onNodeWithText("Quick").performClick().assertIsSelected()
        compose.onNodeWithText("Creator + graphics").performClick()
        compose.onNodeWithText("Half-screen").performClick()
        compose.onNodeWithText("video on top",substring=true).assertIsDisplayed()
        compose.onNodeWithText("Quick").assertIsSelected()
    }
}
