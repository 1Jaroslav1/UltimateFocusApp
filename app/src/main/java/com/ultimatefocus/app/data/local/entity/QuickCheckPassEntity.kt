/**
 * One Quick check: a short pass through an active block. Persisted so that
 * neither the evening allowance nor a running pass resets with the process.
 */
package com.ultimatefocus.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "quick_check_passes")
data class QuickCheckPassEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val packageName: String,
    val startedEpochMs: Long,
    val endsEpochMs: Long,
)
