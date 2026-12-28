/**
 * Holds every app's timed session (at most one per app) and decides when each
 * clock runs. Single source of truth for:
 *  - the launch interceptors: no picker while an app still has minutes left;
 *  - the 1-minute warning (ULT-80) and the session-end behavior (ULT-81).
 *
 * A session leaves only when its time-out was handled (endSession), or when
 * the user stayed away for the whole break. SessionKeeper saves sessions, so
 * restarting the launcher or the phone does not reset them.
 *
 * Without the accessibility service nobody reports what is on screen; a clock
 * then keeps running until another app is launched from the launcher.
 *
 * Covers: ULT-78
 */
package com.ultimatefocus.app.domain.service

import com.ultimatefocus.app.domain.model.ActiveSession
import com.ultimatefocus.app.domain.model.SessionExpiryMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SessionTimerCoordinator @Inject constructor(
    private val clock: Clock,
) {
    private val _sessions = MutableStateFlow<Map<String, ActiveSession>>(emptyMap())
    val sessions: StateFlow<Map<String, ActiveSession>> = _sessions.asStateFlow()

    private val _returns = MutableSharedFlow<ActiveSession>(
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Emits a session with minutes left when the user comes back to its app. */
    val returns: SharedFlow<ActiveSession> = _returns.asSharedFlow()

    private val restored = CompletableDeferred<Unit>()

    /** Suspends until saved sessions are loaded; ask before showing the picker. */
    suspend fun awaitRestored() = restored.await()

    @Synchronized
    fun restore(saved: List<ActiveSession>) {
        // A session started while loading is newer than its saved version.
        _sessions.value = saved.associateBy { it.packageName } + _sessions.value
        restored.complete(Unit)
    }

    @Synchronized
    fun startSession(
        packageName: String,
        appLabel: String,
        durationMinutes: Int,
        expiryMode: SessionExpiryMode,
    ): ActiveSession {
        val now = clock.now()
        val session = ActiveSession(
            packageName = packageName,
            appLabel = appLabel,
            startedEpochMs = now,
            durationMinutes = durationMinutes,
            expiryMode = expiryMode,
        )
        _sessions.value =
            _sessions.value.mapValues { it.value.pausedAt(now) } + (packageName to session)
        return session
    }

    fun sessionFor(packageName: String): ActiveSession? = _sessions.value[packageName]

    /** True while [packageName] has minutes left, running or paused. */
    fun isSessionActiveFor(packageName: String): Boolean {
        val session = sessionFor(packageName) ?: return false
        val now = clock.now()
        return session.remainingMsAt(now) > 0L && !session.isBreakOverAt(now)
    }

    /** Milliseconds left in the session for [packageName], or null. */
    fun remainingMsFor(packageName: String): Long? =
        sessionFor(packageName)?.remainingMsAt(clock.now())

    /**
     * Runs the clocks of [packages] and pauses all others. Sessions whose
     * break is over are dropped; those among [packages] are returned, because
     * their app is on screen without a timer and needs a new choice.
     */
    @Synchronized
    fun setOnScreen(packages: Set<String>): Set<String> {
        val now = clock.now()
        val needChoice = mutableSetOf<String>()
        val next = mutableMapOf<String, ActiveSession>()
        for ((pkg, session) in _sessions.value) {
            when {
                session.isBreakOverAt(now) -> if (pkg in packages) needChoice += pkg
                pkg in packages -> {
                    next[pkg] = session.resumedAt(now)
                    announceReturn(session, now)
                }
                else -> next[pkg] = session.pausedAt(now)
            }
        }
        _sessions.value = next
        return needChoice
    }

    /**
     * Screen off: pauses everything but drops nothing, so an app that is still
     * open after a long break is caught by the next setOnScreen.
     */
    @Synchronized
    fun pauseAll() {
        val now = clock.now()
        _sessions.value = _sessions.value.mapValues { it.value.pausedAt(now) }
    }

    /** Books the running stretch as used, so a save loses at most one interval. */
    @Synchronized
    fun checkpoint() {
        val now = clock.now()
        _sessions.value = _sessions.value.mapValues { (_, session) ->
            if (session.isRunning) session.pausedAt(now).resumedAt(now) else session
        }
    }

    @Synchronized
    fun endSession(packageName: String) {
        _sessions.value = _sessions.value - packageName
    }

    /** Ends sessions of apps whose reminder was turned off. */
    @Synchronized
    fun keepOnly(packages: Set<String>) {
        _sessions.value = _sessions.value.filterKeys { it in packages }
    }

    private fun announceReturn(session: ActiveSession, now: Long) {
        val pausedSince = session.pausedSinceEpochMs ?: return
        // Brief covers (dialogs, the launch-delay screen) are not a return.
        if (now - pausedSince < MIN_ANNOUNCED_MS || session.usedMs < MIN_ANNOUNCED_MS) return
        if (session.remainingMsAt(now) > 0L) _returns.tryEmit(session)
    }

    private companion object {
        const val MIN_ANNOUNCED_MS = 5_000L
    }
}
