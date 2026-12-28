/**
 * Unit tests for SessionTimerCoordinator: every app keeps its own minutes,
 * the clock runs only while the app is on screen, and only a full break earns
 * a new choice.
 *
 * Covers: ULT-78
 */
package com.ultimatefocus.app.domain.service

import app.cash.turbine.test
import com.ultimatefocus.app.domain.model.SessionExpiryMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SessionTimerCoordinatorTest {

    private lateinit var clock: FakeClock
    private lateinit var coordinator: SessionTimerCoordinator

    @Before
    fun setUp() {
        clock = FakeClock(current = 1_000L)
        coordinator = SessionTimerCoordinator(clock)
    }

    private fun start(pkg: String, minutes: Int) =
        coordinator.startSession(pkg, pkg, minutes, SessionExpiryMode.EXIT_APP)

    private fun passMinutes(minutes: Int) { clock.current += minutes * 60_000L }

    private fun minutesLeft(pkg: String): Long? =
        coordinator.remainingMsFor(pkg)?.let { it / 60_000L }

    @Test
    fun startSession_isActiveOnlyForItsPackage() {
        start(ALPHA, 5)
        assertTrue(coordinator.isSessionActiveFor(ALPHA))
        assertFalse(coordinator.isSessionActiveFor(BRAVO))
        assertNull(coordinator.remainingMsFor(BRAVO))
    }

    @Test
    fun openingAnotherApp_keepsTheFirstAppsMinutes() {
        start(ALPHA, 15)
        passMinutes(10)
        start(BRAVO, 5)
        passMinutes(1)
        coordinator.setOnScreen(setOf(ALPHA))

        assertTrue(coordinator.isSessionActiveFor(ALPHA))
        assertEquals(5L, minutesLeft(ALPHA))
        assertEquals(4L, minutesLeft(BRAVO))
    }

    @Test
    fun awayShorterThanTheSession_givesNoNewChoice() {
        start(ALPHA, 25)
        passMinutes(20)
        coordinator.setOnScreen(emptySet())
        passMinutes(24)

        assertTrue(coordinator.setOnScreen(setOf(ALPHA)).isEmpty())
        assertEquals(5L, minutesLeft(ALPHA))
    }

    @Test
    fun awayForTheWholeBreak_asksAgain() {
        start(ALPHA, 25)
        passMinutes(20)
        coordinator.setOnScreen(emptySet())
        passMinutes(25)

        assertFalse(coordinator.isSessionActiveFor(ALPHA))
        assertEquals(setOf(ALPHA), coordinator.setOnScreen(setOf(ALPHA)))
        assertNull(coordinator.sessionFor(ALPHA))
    }

    @Test
    fun shortSession_stillNeedsTheMinimumBreak() {
        start(ALPHA, 5)
        passMinutes(4)
        coordinator.setOnScreen(emptySet())
        passMinutes(14)
        assertTrue(coordinator.isSessionActiveFor(ALPHA))
        passMinutes(1)
        assertFalse(coordinator.isSessionActiveFor(ALPHA))
    }

    @Test
    fun screenOffForTheWholeBreak_asksAgainInAnAppLeftOpen() {
        start(ALPHA, 15)
        coordinator.pauseAll()
        passMinutes(20)
        coordinator.pauseAll()
        assertEquals(setOf(ALPHA), coordinator.setOnScreen(setOf(ALPHA)))
    }

    @Test
    fun usedUpMinutes_endTheSessionAndNeverGoNegative() {
        start(ALPHA, 1)
        passMinutes(5)
        assertFalse(coordinator.isSessionActiveFor(ALPHA))
        assertEquals(0L, coordinator.remainingMsFor(ALPHA))
    }

    @Test
    fun checkpoint_doesNotChangeTheRemainingTime() {
        start(ALPHA, 10)
        passMinutes(3)
        coordinator.checkpoint()
        assertEquals(3 * 60_000L, coordinator.sessionFor(ALPHA)!!.usedMs)
        passMinutes(2)
        assertEquals(5L, minutesLeft(ALPHA))
    }

    @Test
    fun restore_keepsSavedMinutesButNotOverANewerSession() {
        val saved = listOf(
            start(ALPHA, 15).copy(usedMs = 10 * 60_000L).pausedAt(clock.current),
            start(BRAVO, 15).pausedAt(clock.current),
        )
        coordinator = SessionTimerCoordinator(clock)
        start(BRAVO, 5)
        coordinator.restore(saved)

        assertEquals(5L, minutesLeft(ALPHA))
        assertEquals(5L, minutesLeft(BRAVO))
    }

    @Test
    fun endSessionAndKeepOnly_removeSessions() {
        start(ALPHA, 5)
        start(BRAVO, 5)
        coordinator.endSession(ALPHA)
        assertNull(coordinator.sessionFor(ALPHA))
        coordinator.keepOnly(emptySet())
        assertTrue(coordinator.sessions.value.isEmpty())
    }

    @Test
    fun returns_announcesARealReturnButNotABriefCover() = runTest {
        coordinator.returns.test {
            start(ALPHA, 15)
            passMinutes(10)
            coordinator.setOnScreen(emptySet())
            clock.current += 1_000L
            coordinator.setOnScreen(setOf(ALPHA))
            expectNoEvents()

            coordinator.setOnScreen(emptySet())
            passMinutes(1)
            coordinator.setOnScreen(setOf(ALPHA))
            assertEquals(ALPHA, awaitItem().packageName)
        }
    }

    private companion object {
        const val ALPHA = "com.alpha"
        const val BRAVO = "com.bravo"
    }
}
