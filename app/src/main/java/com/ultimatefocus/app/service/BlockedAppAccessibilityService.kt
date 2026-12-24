/**
 * System-layer enforcement of app blocks AND of the In-App Time Reminder
 * launch gate. Subscribes to window-state-changed events so whenever a
 * blocked package comes to the foreground via ANY path (Settings, recents,
 * a notification tap, another app's intent, Play Store) the user is
 * redirected to BlockedAppActivity on top; whenever a reminder-enabled
 * package comes foreground without an in-flight session, the user is
 * routed to the SessionDurationPickerActivity instead (ULT-78).
 *
 * Reads the "currently blocked packages" set from BlockingSourceCoordinator
 * which unifies manual blocks (ULT-20), recurring schedules (ULT-24), and
 * tag-derived blocks (ULT-75); reads the reminder-enabled set from
 * SessionTimerRepository (ULT-77). Both sets are cached in memory so the
 * hot-path event handler avoids DB hits per window transition.
 *
 * Events alone miss a quick reopen, a block that starts while the app is
 * already open, and split-screen / picture-in-picture windows. A watchdog
 * therefore re-checks the visible windows every WATCHDOG_INTERVAL_MS while
 * the screen is on and something is blocked, and immediately whenever the
 * blocked set changes.
 *
 * Debounce + system-UI / own-package exclusion live in
 * BlockedAppForegroundHandler so they can be unit-tested without booting the
 * service lifecycle.
 *
 * Note: session-expiry side-effect dispatch (ULT-81) is owned by
 * SessionExpiryRunner started from UltimateFocusApp.onCreate, NOT by
 * this service. That keeps mode dispatch process-lifetime so a killed
 * or disabled accessibility service does not leave the user with a
 * silently-failing timer.
 *
 * Covers: ULT-20, ULT-21, ULT-24, ULT-75, ULT-78
 */
package com.ultimatefocus.app.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Intent
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.PowerManager
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.ultimatefocus.app.domain.model.ActiveBlockInfo
import com.ultimatefocus.app.domain.model.SessionExpiryMode
import com.ultimatefocus.app.domain.repository.QuickCheckRepository
import com.ultimatefocus.app.domain.repository.SessionTimerRepository
import com.ultimatefocus.app.domain.service.BlockedAppForegroundHandler
import com.ultimatefocus.app.domain.service.BlockingSourceCoordinator
import com.ultimatefocus.app.domain.service.Clock
import com.ultimatefocus.app.domain.service.ForegroundAction
import com.ultimatefocus.app.domain.service.SessionTimerCoordinator
import com.ultimatefocus.app.ui.blocked.BlockedAppActivity
import com.ultimatefocus.app.ui.sessiontimer.SessionDurationPickerActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class BlockedAppAccessibilityService : AccessibilityService() {

    @Inject
    lateinit var coordinator: BlockingSourceCoordinator

    @Inject
    lateinit var foregroundHandler: BlockedAppForegroundHandler

    @Inject
    lateinit var clock: Clock

    @Inject
    lateinit var sessionTimerRepository: SessionTimerRepository

    @Inject
    lateinit var sessionTimerCoordinator: SessionTimerCoordinator

    @Inject
    lateinit var quickCheckRepository: QuickCheckRepository

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private val activeBlocked = MutableStateFlow<Set<String>>(emptySet())

    @Volatile
    private var quickCheckPasses: Set<String> = emptySet()

    @Volatile
    private var reminderEnabled: Set<String> = emptySet()

    @Volatile
    private var defaultExpiryMode: SessionExpiryMode = SessionExpiryMode.ONLY_REMINDER

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "connected")
        coordinator.observeActivePackageNames()
            .onEach {
                activeBlocked.value = it
                Log.d(TAG, "activeBlocked updated: $it")
            }
            .launchIn(scope)
        quickCheckRepository.observeActivePackages()
            .onEach { quickCheckPasses = it }
            .launchIn(scope)
        sessionTimerRepository.observeEnabledPackages()
            .onEach {
                reminderEnabled = it
                Log.d(TAG, "reminderEnabled updated: $it")
            }
            .launchIn(scope)
        sessionTimerRepository.observeSettings()
            .onEach { defaultExpiryMode = it.expiryMode }
            .launchIn(scope)
        startWatchdog()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        val sessionActiveFor = sessionTimerCoordinator.active.value
            ?.takeIf { it.packageName == pkg && clock.now() < it.endsEpochMs }
            ?.let { setOf(it.packageName) } ?: emptySet()
        val decision = foregroundHandler.onForegroundPackage(
            packageName = pkg,
            nowMs = clock.now(),
            activeBlocked = activeBlocked.value,
            ownPackage = packageName,
            reminderEnabled = reminderEnabled,
            // A Quick check is already timed, so it needs no session.
            sessionActiveFor = sessionActiveFor + quickCheckPasses,
        )
        when (decision) {
            is ForegroundAction.ShowBlocked -> {
                Log.d(TAG, "redirecting blocked foreground pkg=$pkg")
                scope.launch { redirect(pkg, goHomeFirst = false) }
            }
            is ForegroundAction.RequireSessionDuration -> {
                Log.d(TAG, "routing to duration picker pkg=$pkg")
                scope.launch { showDurationPicker(pkg) }
            }
            ForegroundAction.Ignore -> Unit
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun startWatchdog() {
        val powerManager = getSystemService(PowerManager::class.java)
        scope.launch {
            // collectLatest restarts the loop on every change, so a block that
            // begins while its app is open is enforced at once.
            activeBlocked.collectLatest { blocked ->
                while (blocked.isNotEmpty()) {
                    if (powerManager.isInteractive) {
                        runCatching { checkVisibleWindows(blocked) }
                            .onFailure { Log.w(TAG, "watchdog check failed", it) }
                    }
                    delay(WATCHDOG_INTERVAL_MS)
                }
            }
        }
    }

    private fun checkVisibleWindows(blocked: Set<String>) {
        val appWindows = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val (pip, regular) = appWindows.partition { it.isInPictureInPictureMode }

        val toEvict = foregroundHandler.findBlockedToEvict(
            visiblePackages = regular.packageNames(),
            nowMs = clock.now(),
            activeBlocked = blocked,
            ownPackage = packageName,
        )
        if (toEvict != null) {
            Log.d(TAG, "watchdog evicting pkg=$toEvict")
            // Launched separately so a blocked-set change can't cancel it midway.
            scope.launch { redirect(toEvict, goHomeFirst = true) }
        }

        // A picture-in-picture window can't be closed from here, and redirecting
        // every tick would lock the user out of the phone — so just stop playback.
        pip.packageNames().filter { it in blocked }.forEach { pkg ->
            scope.launch { if (coordinator.activeBlockInfo(pkg) != null) pauseMedia(pkg) }
        }
    }

    private fun List<AccessibilityWindowInfo>.packageNames(): Set<String> =
        mapNotNull { it.root?.packageName?.toString() }.toSet()

    /**
     * Pauses only [pkg]'s own playback. Needs notification-listener access;
     * without it Android refuses the session list and this is a no-op.
     */
    private fun pauseMedia(pkg: String) {
        runCatching {
            getSystemService(MediaSessionManager::class.java)
                .getActiveSessions(
                    ComponentName(this, BlockedAppNotificationListenerService::class.java),
                )
                .filter { it.packageName == pkg }
                .filter { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                .forEach { it.transportControls.pause() }
        }
    }

    /**
     * [goHomeFirst] is for the watchdog: the plain redirect was missed or did
     * not stick, and Home also dissolves a split-screen pair.
     */
    private suspend fun redirect(pkg: String, goHomeFirst: Boolean) {
        val info: ActiveBlockInfo = coordinator.activeBlockInfo(pkg) ?: return
        pauseMedia(pkg)
        if (goHomeFirst) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            delay(HOME_SETTLE_MS)
        }
        showReminder(pkg, info)
    }

    private fun showReminder(pkg: String, info: ActiveBlockInfo) {
        val label = runCatching {
            val pm = packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
        val intent = when (info) {
            is ActiveBlockInfo.Manual -> BlockedAppActivity.intent(
                context = this,
                packageName = pkg,
                appLabel = label,
                blockedUntilEpochMs = info.blockedUntilEpochMs,
                durationLabel = info.durationLabel,
                scheduleName = null,
            )
            is ActiveBlockInfo.Scheduled -> BlockedAppActivity.intent(
                context = this,
                packageName = pkg,
                appLabel = label,
                blockedUntilEpochMs = info.blockedUntilEpochMs,
                durationLabel = "",
                scheduleName = info.scheduleName,
            )
            is ActiveBlockInfo.Tag -> BlockedAppActivity.intent(
                context = this,
                packageName = pkg,
                appLabel = label,
                blockedUntilEpochMs = info.blockedUntilEpochMs,
                durationLabel = info.durationLabel,
                scheduleName = null,
            )
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    private suspend fun showDurationPicker(pkg: String) {
        val label = runCatching {
            val pm = packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
        // Read the latest default mode from the repository here rather than
        // the cached @Volatile field — guarantees we never use a stale
        // value during the brief window between settings change and the
        // Flow's next emission.
        val freshDefault = sessionTimerRepository.observeSettings().first().expiryMode
        val intent = SessionDurationPickerActivity.intent(
            context = this,
            packageName = pkg,
            appLabel = label,
            defaultMode = freshDefault,
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    companion object {
        private const val TAG = "BlockedAppA11y"
        private const val WATCHDOG_INTERVAL_MS = 1_000L
        private const val HOME_SETTLE_MS = 300L
    }
}
