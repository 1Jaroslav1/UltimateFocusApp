/**
 * Wires SessionWarningStateMachine to a 1-second ticker so the warning
 * popup fires at the right moment without polling the UI thread. Exposes
 * a Flow<SessionWarningEvent> the Application layer collects to surface
 * the actual Toast.
 *
 * Pure-logic / Android-free: SessionWarningController itself does not
 * touch any Android symbols — the Toast presentation is handled by the
 * Application class observer (SessionWarningPresenter). This keeps the
 * controller unit-testable on the JVM with virtual time.
 *
 * Covers: ULT-80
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

data class SessionWarningEvent(
    val packageName: String,
    val appLabel: String,
    val remainingMs: Long,
)

@Singleton
class SessionWarningController @Inject constructor(
    private val coordinator: SessionTimerCoordinator,
    private val clock: Clock,
) {

    private val stateMachine = SessionWarningStateMachine()

    fun warningEvents(
        tickIntervalMs: Long = DEFAULT_TICK_MS,
        thresholdMs: Long = SessionWarningStateMachine.DEFAULT_THRESHOLD_MS,
    ): Flow<SessionWarningEvent> {
        val ticker = ticker(tickIntervalMs)
        return combine(coordinator.sessions, ticker) { sessions, _ -> sessions }
            .transform { sessions ->
                // Paused sessions stay quiet: their app is not on screen.
                sessions.values.filter { it.isRunning }
                    .mapNotNull { warningFor(it, thresholdMs) }
                    .forEach { emit(it) }
            }
    }

    private fun warningFor(session: ActiveSession, thresholdMs: Long): SessionWarningEvent? {
        val now = clock.now()
        if (!stateMachine.shouldWarn(session, now, thresholdMs)) return null
        return SessionWarningEvent(
            packageName = session.packageName,
            appLabel = session.appLabel,
            remainingMs = session.remainingMsAt(now),
        )
    }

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
