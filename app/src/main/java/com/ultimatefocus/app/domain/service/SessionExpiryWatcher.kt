/**
 * Watches every session's clock and emits exactly one
 * SessionExpiryEffect when a session reaches zero. BlockedAppAccessibility-
 * Service consumes the events and invokes the actual Android side effects
 * (goHome, block, start the overlay activity, post a notification) — the
 * AccessibilityService context is used so background activity launches
 * work on Android 10+ (app-context launches are forbidden there). This
 * class stays JVM-pure and unit-testable with virtual time.
 *
 * Latching by (packageName, startedEpochMs) ensures one effect per
 * session even if multiple ticks see remaining ≤ 0 before the
 * coordinator clears the active slot.
 *
 * Covers: ULT-81
 */
package com.ultimatefocus.app.domain.service

import com.ultimatefocus.app.domain.model.ActiveSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transform
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds

@Singleton
class SessionExpiryWatcher @Inject constructor(
    private val coordinator: SessionTimerCoordinator,
    private val clock: Clock,
) {

    private val dispatched = mutableSetOf<ExpiryKey>()

    private data class ExpiryKey(val packageName: String, val startedEpochMs: Long)

    fun expiryEffects(tickIntervalMs: Long = DEFAULT_TICK_MS): Flow<SessionExpiryEffect> {
        val ticker = ticker(tickIntervalMs)
        return combine(coordinator.sessions, ticker) { sessions, _ -> sessions.values }
            .transform { sessions -> newlyExpired(sessions).forEach { emit(it) } }
    }

    // Paused sessions count too: the user can leave in the same second the
    // time runs out, and that must not skip the session-end behavior.
    private fun newlyExpired(sessions: Collection<ActiveSession>): List<SessionExpiryEffect> {
        dispatched.retainAll(sessions.map { it.key() }.toSet())
        val now = clock.now()
        return sessions
            .filter { it.remainingMsAt(now) == 0L && dispatched.add(it.key()) }
            .map(SessionExpiryDispatcher::effectFor)
    }

    private fun ActiveSession.key() = ExpiryKey(packageName, startedEpochMs)

    private fun ticker(intervalMs: Long): Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(intervalMs.milliseconds)
        }
    }

    companion object {
        const val DEFAULT_TICK_MS: Long = 1_000L
    }
}
