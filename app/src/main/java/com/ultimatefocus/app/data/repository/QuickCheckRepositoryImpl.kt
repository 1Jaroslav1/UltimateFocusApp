/**
 * Room-backed QuickCheckRepository. While a pass is running the active set is
 * re-evaluated every second against the wall clock rather than with one long
 * delay(), because delay() stands still while the phone sleeps and would let
 * a pass overrun.
 */
package com.ultimatefocus.app.data.repository

import com.ultimatefocus.app.data.local.dao.QuickCheckDao
import com.ultimatefocus.app.data.local.entity.QuickCheckExcludedAppEntity
import com.ultimatefocus.app.data.local.entity.QuickCheckPassEntity
import com.ultimatefocus.app.domain.repository.QuickCheckRepository
import com.ultimatefocus.app.domain.repository.QuickCheckRepository.Companion.DAY_START_HOUR
import com.ultimatefocus.app.domain.repository.QuickCheckRepository.Companion.PASSES_PER_DAY
import com.ultimatefocus.app.domain.repository.QuickCheckRepository.Companion.PASS_MINUTES
import com.ultimatefocus.app.domain.service.Clock
import com.ultimatefocus.app.domain.service.ZoneIdProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class QuickCheckRepositoryImpl @Inject constructor(
    private val dao: QuickCheckDao,
    private val clock: Clock,
    private val zoneIdProvider: ZoneIdProvider,
) : QuickCheckRepository {

    private val startMutex = Mutex()

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeActivePackages(): Flow<Set<String>> =
        dao.observePasses().transformLatest { passes ->
            while (true) {
                val now = clock.now()
                val active = passes.filter { it.endsEpochMs > now }
                emit(active.map { it.packageName }.toSet())
                val nextEnd = active.minOfOrNull { it.endsEpochMs } ?: break
                delay((nextEnd - now).coerceAtMost(RECHECK_MS))
            }
        }.distinctUntilChanged()

    override suspend fun hasActivePass(packageName: String): Boolean =
        dao.hasActivePass(packageName, clock.now())

    override suspend fun passesLeft(): Int =
        (PASSES_PER_DAY - dao.countSince(dayStartEpochMs())).coerceAtLeast(0)

    override suspend fun startPass(packageName: String): Boolean = startMutex.withLock {
        if (packageName in observeExcluded().first()) return false
        if (passesLeft() == 0) return false
        val now = clock.now()
        dao.deletePassesBefore(dayStartEpochMs())
        dao.insertPass(
            QuickCheckPassEntity(
                packageName = packageName,
                startedEpochMs = now,
                endsEpochMs = now + PASS_MINUTES * 60_000L,
            ),
        )
        true
    }

    override fun observeExcluded(): Flow<Set<String>> =
        dao.observeExcluded().map { it.toSet() }

    override suspend fun setExcluded(packageName: String, excluded: Boolean) {
        if (excluded) dao.exclude(QuickCheckExcludedAppEntity(packageName))
        else dao.include(packageName)
    }

    private fun dayStartEpochMs(): Long {
        val now = Instant.ofEpochMilli(clock.now()).atZone(zoneIdProvider.current())
        val todayStart = now.toLocalDate().atTime(DAY_START_HOUR, 0).atZone(now.zone)
        val start = if (now.isBefore(todayStart)) todayStart.minusDays(1) else todayStart
        return start.toInstant().toEpochMilli()
    }

    private companion object {
        const val RECHECK_MS = 1_000L
    }
}
