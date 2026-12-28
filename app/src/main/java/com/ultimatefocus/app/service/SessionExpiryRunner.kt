/**
 * Process-lifetime consumer that turns SessionExpiryEffect events into
 * concrete Android side effects:
 *  - LaunchOverlayCountdown → goHome() FIRST (HOME intent has the
 *    background-launch exception → brings the launcher to foreground),
 *    brief delay, then startActivity(SessionExpiredOverlayActivity).
 *    With the launcher momentarily foreground the second startActivity
 *    is allowed even on API 29+. If the second launch is still rejected
 *    on some OEM the user lands on the home screen and re-tap will
 *    correctly re-trigger the picker (the session was already cleared).
 *                             If the user has already left the app, the
 *                             session just ends: no jump to home, no overlay.
 *  - GoHomeOnly             → SystemActions.goHome() (only if the app is
 *                             still on screen) + a block for the break.
 *  - GoHomeAndBlock         → as GoHomeOnly. Also starts a
 *                             growing break for the app's block-together
 *                             tags (CategoryBreaks).
 *  - ShowReminderOnly       → Toast at expiry, then a recurring 5-minute
 *                             reminder loop showing accumulated time
 *                             ("You spent N min in <App>") until the user
 *                             leaves the app or starts a new session for it
 *                             (or the process dies). The session record is
 *                             kept until then, so the loop can tell.
 *
 * Started from UltimateFocusApp.onCreate so dispatch is process-lifetime
 * — independent of whether the AccessibilityService is currently
 * connected. (We previously moved this into the AccessibilityService to
 * gain background-activity-launch privileges, but that introduced a
 * regression where modes failed to fire if accessibility was off /
 * killed; the goHome-then-startActivity sequencing in the overlay
 * branch restores Mode 1 without that dependency.)
 *
 * Covers: ULT-81
 */
package com.ultimatefocus.app.service

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.ultimatefocus.app.domain.model.ActiveSession
import com.ultimatefocus.app.domain.repository.BlockedAppRepository
import com.ultimatefocus.app.domain.service.CategoryBreaks
import com.ultimatefocus.app.domain.service.Clock
import com.ultimatefocus.app.domain.service.SessionExpiryEffect
import com.ultimatefocus.app.domain.service.SessionExpiryWatcher
import com.ultimatefocus.app.domain.service.SessionTimerCoordinator
import com.ultimatefocus.app.domain.service.SystemActions
import com.ultimatefocus.app.ui.sessiontimer.SessionExpiredOverlayActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SessionExpiryRunner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val watcher: SessionExpiryWatcher,
    private val coordinator: SessionTimerCoordinator,
    private val systemActions: SystemActions,
    private val clock: Clock,
    private val blockedAppRepository: BlockedAppRepository,
    private val categoryBreaks: CategoryBreaks,
) {

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val mainHandler = Handler(Looper.getMainLooper())
    private var started = false

    fun start() {
        if (started) return
        started = true
        watcher.expiryEffects()
            .onEach { effect -> scope.launch { dispatchExpiryEffect(effect) } }
            .launchIn(scope)
    }

    private suspend fun dispatchExpiryEffect(effect: SessionExpiryEffect) {
        val session = coordinator.sessionFor(effect.packageName) ?: return
        when (effect) {
            is SessionExpiryEffect.LaunchOverlayCountdown -> {
                if (!session.isRunning) {
                    coordinator.endSession(effect.packageName)
                    return
                }
                // Bring the launcher foreground via the HOME intent (which
                // is one of the few startActivity calls allowed from a
                // background app context) so the next startActivity for
                // the overlay can succeed.
                systemActions.goHome()
                delay(OVERLAY_HANDOFF_DELAY_MS)
                val intent = SessionExpiredOverlayActivity.intent(
                    context = context,
                    packageName = effect.packageName,
                    appLabel = effect.appLabel,
                )
                runCatching { context.startActivity(intent) }
                // The overlay clears the session in its bind() — leave
                // coordinator state alone here.
            }
            is SessionExpiryEffect.GoHomeOnly -> {
                if (session.isRunning) systemActions.goHome()
                blockApp(effect.packageName, effect.blockDurationMinutes)
                coordinator.endSession(effect.packageName)
            }
            is SessionExpiryEffect.GoHomeAndBlock -> {
                if (session.isRunning) systemActions.goHome()
                val breakMinutes = categoryBreaks.startFor(
                    packageName = effect.packageName,
                    sessionStartedEpochMs = session.startedEpochMs,
                )
                // The app itself stays blocked for whichever is longer, so its
                // reminder never promises an earlier end than the category's.
                blockApp(
                    effect.packageName,
                    maxOf(effect.blockDurationMinutes, breakMinutes ?: 0),
                )
                coordinator.endSession(effect.packageName)
            }
            is SessionExpiryEffect.ShowReminderOnly -> {
                if (!session.isRunning) {
                    coordinator.endSession(effect.packageName)
                    return
                }
                val target = effect.appLabel.ifBlank { "this app" }
                showSpentToast(target, effect.minutesSpent)
                // Ends the session itself once the user has moved on.
                runRepeatingReminder(session, target)
            }
        }
    }

    private suspend fun blockApp(packageName: String, minutes: Int) {
        blockedAppRepository.blockForMillis(
            packageName = packageName,
            durationMillis = minutes * 60_000L,
            label = "${minutes}m",
        )
    }

    /**
     * Fires a "You spent N min in <App>" toast every REMINDER_REPEAT_MS,
     * with N being the minutes the app was on screen. Stops on:
     *  - the user having left the app or started a new session for it, OR
     *  - hitting MAX_REPEAT_TICKS (capped so a forgotten session in a
     *    backgrounded launcher does not fire toasts indefinitely).
     *
     * Suspends inside the dispatcher coroutine so cancellation
     * propagates from the parent scope on process death.
     */
    private suspend fun runRepeatingReminder(
        expiredSession: ActiveSession,
        targetLabel: String,
    ) {
        var ticks = 0
        while (ticks < MAX_REPEAT_TICKS) {
            delay(REMINDER_REPEAT_MS)
            val current = coordinator.sessionFor(expiredSession.packageName)
            // A new (or no) session: this one is already gone.
            if (current?.startedEpochMs != expiredSession.startedEpochMs) return
            if (!current.isRunning) break
            ticks++
            showSpentToast(targetLabel, (current.usedMsAt(clock.now()) / 60_000L).toInt())
        }
        // Left the app or hit the cap: the next launch asks for minutes again.
        coordinator.endSession(expiredSession.packageName)
    }

    private fun showSpentToast(targetLabel: String, minutes: Int) {
        val text = "You spent $minutes min in $targetLabel"
        mainHandler.post {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }

    private companion object {
        /**
         * Brief gap between firing the HOME intent and the overlay's
         * startActivity. 300ms gives Android time to process the home
         * intent so the launcher counts as foreground for the second
         * launch — anecdotally enough on modern devices, low enough that
         * the user doesn't see a flicker.
         */
        const val OVERLAY_HANDOFF_DELAY_MS: Long = 300L

        /**
         * Cadence of the Mode 4 (ONLY_REMINDER) repeating popup after the
         * initial session-end toast. The user keeps getting nudged with
         * cumulative time spent until they consciously start a new session.
         */
        const val REMINDER_REPEAT_MS: Long = 5L * 60L * 1_000L

        /**
         * Cap on how many post-expiry toasts will fire for a single
         * Mode 4 session. 11 ticks × 5 min = 55 min of nudges past
         * expiry, which keeps things bounded if the user navigates away
         * without consciously ending the session (we have no foreground
         * signal here to detect that).
         */
        const val MAX_REPEAT_TICKS: Int = 11
    }
}
