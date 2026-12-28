/**
 * Keeps timed sessions across restarts: loads them into the coordinator at app
 * start, then saves every change plus a regular checkpoint while a clock is
 * running. Also ends sessions of apps whose reminder gets turned off.
 */
package com.ultimatefocus.app.service

import android.util.Log
import com.ultimatefocus.app.data.local.dao.TimedSessionDao
import com.ultimatefocus.app.data.local.entity.TimedSessionEntity
import com.ultimatefocus.app.domain.model.ActiveSession
import com.ultimatefocus.app.domain.model.SessionExpiryMode
import com.ultimatefocus.app.domain.repository.SessionTimerRepository
import com.ultimatefocus.app.domain.service.SessionTimerCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SessionKeeper @Inject constructor(
    private val dao: TimedSessionDao,
    private val coordinator: SessionTimerCoordinator,
    private val repository: SessionTimerRepository,
) {

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    fun start() {
        scope.launch {
            val saved = runCatching { dao.getAll().mapNotNull { it.toDomain() } }
                .onFailure { Log.w(TAG, "loading sessions failed", it) }
                .getOrDefault(emptyList())
            // Must run even after a failure: launches wait for it.
            coordinator.restore(saved)
            launch { repository.observeActivePackages().collect(coordinator::keepOnly) }
            saveChanges()
        }
    }

    private suspend fun saveChanges() {
        coordinator.sessions.collectLatest { sessions ->
            withContext(NonCancellable) {
                runCatching { dao.replaceAll(sessions.values.map { it.toEntity() }) }
                    .onFailure { Log.w(TAG, "saving sessions failed", it) }
            }
            if (sessions.values.any { it.isRunning }) {
                delay(CHECKPOINT_MS)
                // Changes the sessions, which brings us back here to save.
                coordinator.checkpoint()
            }
        }
    }

    private fun ActiveSession.toEntity() = TimedSessionEntity(
        packageName = packageName,
        appLabel = appLabel,
        startedEpochMs = startedEpochMs,
        durationMinutes = durationMinutes,
        expiryMode = expiryMode.name,
        usedMs = usedMs,
        pausedSinceEpochMs = pausedSinceEpochMs ?: runningSinceEpochMs ?: startedEpochMs,
    )

    private fun TimedSessionEntity.toDomain(): ActiveSession? {
        val mode = SessionExpiryMode.entries.firstOrNull { it.name == expiryMode } ?: return null
        return ActiveSession(
            packageName = packageName,
            appLabel = appLabel,
            startedEpochMs = startedEpochMs,
            durationMinutes = durationMinutes,
            expiryMode = mode,
            usedMs = usedMs,
            runningSinceEpochMs = null,
            pausedSinceEpochMs = pausedSinceEpochMs,
        )
    }

    private companion object {
        const val TAG = "SessionKeeper"
        const val CHECKPOINT_MS = 15_000L
    }
}
