package com.cutagent.editor.engine

import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PreviewScrubTest {
    @Test
    fun `trim starts immediately and reversals and cancel cannot replay stale frames`() = runTest {
        val positions = mutableListOf<Long>()
        val scrub = PreviewScrub(this, {}, { positions.add(it) })
        val handle = Any()
        scrub.move(handle, 3000, trimming = true)
        assertEquals(listOf(3000L), positions)
        scrub.move(handle, 3100, trimming = true)
        scrub.move(handle, 2800, trimming = true)
        advanceTimeBy(34)
        assertEquals(listOf(3000L, 2800L), positions)
        scrub.move(handle, 3500, trimming = true)
        scrub.interrupt()
        advanceTimeBy(100)
        assertEquals(listOf(3000L, 2800L), positions)
        assertFalse(scrub.active)
    }

    @Test
    fun `rapid forward and backward moves skip stale positions and land immediately on release`() = runTest {
        val calls = mutableListOf<String>()
        val scrub = PreviewScrub(this, { calls += "mode:$it" }, { calls += "seek:$it" })
        val timeline = Any()

        scrub.move(timeline, 20_000)
        advanceTimeBy(20)
        scrub.move(timeline, 32_000)
        advanceTimeBy(40)
        runCurrent()
        assertEquals(listOf("mode:true", "seek:32000"), calls)

        scrub.move(timeline, 24_000)
        scrub.move(timeline, 19_000)
        scrub.finish(timeline)
        advanceTimeBy(120)
        assertEquals(listOf("mode:true", "seek:32000", "seek:19000", "mode:false"), calls)
        assertFalse(scrub.active)
    }

    @Test
    fun `releasing on the last submitted position does not restart the seek`() = runTest {
        val positions = mutableListOf<Long>()
        val scrub = PreviewScrub(this, {}, { positions.add(it) })
        val slider = Any()
        scrub.move(slider, 32_000)
        advanceTimeBy(60)
        runCurrent()
        scrub.finish(slider)
        assertEquals(listOf(32_000L), positions)
    }

    @Test
    fun `a released player or disposed old control cannot send a stale seek`() = runTest {
        val calls = mutableListOf<String>()
        val scrub = PreviewScrub(this, { calls += "mode:$it" }, { calls += "seek:$it" })
        val editor = Any()
        val fullscreen = Any()

        scrub.move(editor, 20_000)
        scrub.move(fullscreen, 32_000)
        scrub.finish(editor)
        scrub.discard()
        advanceTimeBy(120)
        assertEquals(listOf("mode:true", "mode:false", "mode:true"), calls)
        assertFalse(scrub.active)
    }
}
