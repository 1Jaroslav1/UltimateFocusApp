/** Allowance, 05:00 reset, exclusion and expiry rules of Quick checks. */
package com.ultimatefocus.app.data.repository

import app.cash.turbine.test
import com.ultimatefocus.app.data.local.dao.FakeQuickCheckDao
import com.ultimatefocus.app.domain.service.FakeClock
import com.ultimatefocus.app.domain.service.FixedZoneIdProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class QuickCheckRepositoryImplTest {

    private val zone = ZoneId.of("Europe/Warsaw")
    private val clock = FakeClock(at(day = 22, hour = 22))
    private val repo =
        QuickCheckRepositoryImpl(FakeQuickCheckDao(), clock, FixedZoneIdProvider(zone))

    private fun at(day: Int, hour: Int): Long =
        ZonedDateTime.of(2026, 4, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun `allows two passes shared across apps, then refuses`() = runTest {
        assertTrue(repo.startPass("com.a"))
        assertTrue(repo.startPass("com.b"))
        assertEquals(0, repo.passesLeft())
        assertFalse(repo.startPass("com.a"))
    }

    @Test
    fun `allowance survives midnight and resets at five`() = runTest {
        repo.startPass("com.a")
        repo.startPass("com.a")
        clock.current = at(day = 23, hour = 1)
        assertEquals(0, repo.passesLeft())
        clock.current = at(day = 23, hour = 5)
        assertEquals(2, repo.passesLeft())
    }

    @Test
    fun `excluded app gets no pass and spends none`() = runTest {
        repo.setExcluded("com.a", true)
        assertFalse(repo.startPass("com.a"))
        assertEquals(2, repo.passesLeft())
    }

    @Test
    fun `pass ends by itself after five minutes`() = runTest {
        repo.startPass("com.a")
        assertTrue(repo.hasActivePass("com.a"))
        repo.observeActivePackages().test {
            assertEquals(setOf("com.a"), awaitItem())
            clock.current += 5 * 60_000L
            assertEquals(emptySet<String>(), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertFalse(repo.hasActivePass("com.a"))
    }
}
