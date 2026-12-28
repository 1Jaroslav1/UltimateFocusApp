/**
 * Saved state of one app's timed session. Always stored as paused: after a
 * restart nobody knows how long the app stayed open, so time counts up to the
 * last save and resumes once the app is seen on screen again.
 */
package com.ultimatefocus.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "timed_sessions")
data class TimedSessionEntity(
    @PrimaryKey
    val packageName: String,
    val appLabel: String,
    val startedEpochMs: Long,
    val durationMinutes: Int,
    val expiryMode: String,
    val usedMs: Long,
    val pausedSinceEpochMs: Long,
)
