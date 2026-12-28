/**
 * One app's timed session. The clock only runs while the app is on screen:
 * leaving pauses it and returning resumes it, so opening another app never
 * earns a fresh choice of minutes. Only a real break does — see [breakMinutes].
 *
 * Covers: ULT-78
 */
package com.ultimatefocus.app.domain.model

data class ActiveSession(
    val packageName: String,
    val appLabel: String,
    val startedEpochMs: Long,
    val durationMinutes: Int,
    val expiryMode: SessionExpiryMode,
    /** Time used before the current stretch (see [runningSinceEpochMs]). */
    val usedMs: Long = 0L,
    /** Start of the current stretch in the app, or null while paused. */
    val runningSinceEpochMs: Long? = startedEpochMs,
    /** When the user left the app, or null while running. */
    val pausedSinceEpochMs: Long? = null,
) {
    val isRunning: Boolean get() = runningSinceEpochMs != null

    /**
     * How long the user must stay away before choosing minutes again, and how
     * long the exit modes keep the app closed: as long as the session itself,
     * but at least [MIN_BREAK_MINUTES].
     */
    val breakMinutes: Int get() = maxOf(durationMinutes, MIN_BREAK_MINUTES)

    fun usedMsAt(nowMs: Long): Long =
        usedMs + (runningSinceEpochMs?.let { (nowMs - it).coerceAtLeast(0L) } ?: 0L)

    fun remainingMsAt(nowMs: Long): Long =
        (durationMinutes * 60_000L - usedMsAt(nowMs)).coerceAtLeast(0L)

    fun isBreakOverAt(nowMs: Long): Boolean =
        pausedSinceEpochMs != null && nowMs - pausedSinceEpochMs >= breakMinutes * 60_000L

    fun pausedAt(nowMs: Long): ActiveSession =
        if (!isRunning) this
        else copy(
            usedMs = usedMsAt(nowMs),
            runningSinceEpochMs = null,
            pausedSinceEpochMs = nowMs,
        )

    fun resumedAt(nowMs: Long): ActiveSession =
        if (isRunning) this
        else copy(runningSinceEpochMs = nowMs, pausedSinceEpochMs = null)

    companion object {
        const val MIN_BREAK_MINUTES: Int = 15
    }
}
