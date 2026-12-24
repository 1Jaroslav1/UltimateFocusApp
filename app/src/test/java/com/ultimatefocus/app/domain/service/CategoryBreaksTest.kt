/** Escalation and scoping of growing category breaks. */
package com.ultimatefocus.app.domain.service

import com.ultimatefocus.app.domain.model.TagColor
import com.ultimatefocus.app.domain.repository.FakeBlockedTagRepository
import com.ultimatefocus.app.domain.repository.FakeTagRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryBreaksTest {

    private val minute = 60_000L
    private val clock = FakeClock(1_000 * minute)
    private val tags = FakeTagRepository()
    private val blocks = FakeBlockedTagRepository(clock)
    private val breaks = CategoryBreaks(tags, blocks, clock)

    private suspend fun seed(blockTogether: Boolean = true) {
        tags.seedTag(1L, "Social", TagColor.STEEL_BLUE)
        tags.seedAssignment("com.youtube", 1L)
        tags.seedAssignment("com.facebook", 1L)
        tags.setBlockTogether(1L, blockTogether)
    }

    @Test
    fun `hopping between apps of one tag grows the break 15, 30, 60, 60`() = runTest {
        seed()
        val apps = listOf("com.youtube", "com.facebook", "com.youtube", "com.facebook")
        val minutes = apps.map { app ->
            val sessionStart = clock.now()
            clock.current += 15 * minute
            val started = breaks.startFor(app, sessionStart)!!
            assertTrue(blocks.isTagBlocked(1L))
            clock.current += started * minute + minute
            assertFalse(blocks.isTagBlocked(1L))
            started
        }
        assertEquals(listOf(15, 30, 60, 60), minutes)
    }

    @Test
    fun `staying away longer than an hour starts over`() = runTest {
        seed()
        breaks.startFor("com.youtube", clock.now() - 15 * minute)
        clock.current += (15 + 61) * minute
        assertEquals(15, breaks.startFor("com.youtube", clock.now()))
    }

    @Test
    fun `a long session started right after the break still counts as coming back`() = runTest {
        seed()
        breaks.startFor("com.youtube", clock.now() - 15 * minute)
        clock.current += 16 * minute
        val start = clock.now()
        clock.current += 120 * minute
        assertEquals(30, breaks.startFor("com.facebook", start))
    }

    @Test
    fun `tag without block-together is left alone`() = runTest {
        seed(blockTogether = false)
        assertNull(breaks.startFor("com.youtube", clock.now()))
        assertFalse(blocks.isTagBlocked(1L))
    }
}
