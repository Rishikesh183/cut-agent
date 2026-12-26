package com.cutagent.editor.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.cutagent.editor.motion.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w400dp-h900dp")
class TeamScreenTest {
    @get:Rule val compose=createComposeRule()

    @Test fun `the creator sees who asked for what and starts it with one tap`() {
        val taps=mutableListOf<String>()
        val request=TeamRequest("a","Ravi","plan","t",notes="More stats",durationS=42.0,captions="Naman Dhir 42 runs")
        compose.setContent {TeamRequestCard(request,true,{taps+="start"},{taps+="decline"})}
        compose.onNodeWithText("Ravi · plan the graphics").assertIsDisplayed()
        compose.onNodeWithText("Naman Dhir 42 runs",substring=true).assertIsDisplayed()
        compose.onNodeWithText("Notes: More stats").assertIsDisplayed()
        assertTrue(taps.isEmpty())
        compose.onNodeWithText("Start AI").performClick();compose.onNodeWithText("Decline").performClick()
        assertEquals(listOf("start","decline"),taps)
    }
    @Test fun `joining names the PC and warns before replacing a connection`() {
        var joined=false
        compose.setContent {JoinTeamDialog(MotionConfig("https://pc.example.ts.net","secret-token","Ravi"),true,{joined=true},{})}
        compose.onNodeWithText("Join as Ravi?").assertIsDisplayed()
        compose.onNodeWithText("pc.example.ts.net",substring=true).assertIsDisplayed()
        compose.onNodeWithText("replaces the PC",substring=true).assertIsDisplayed()
        compose.onAllNodesWithText("secret-token",substring=true).assertCountEquals(0)
        assertFalse(joined);compose.onNodeWithText("Join").performClick();assertTrue(joined)
    }
}
