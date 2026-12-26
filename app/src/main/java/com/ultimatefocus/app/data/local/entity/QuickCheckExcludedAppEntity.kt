/** An app the user has ruled out of Quick checks: its blocks have no pass. */
package com.ultimatefocus.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "quick_check_excluded_apps")
data class QuickCheckExcludedAppEntity(
    @PrimaryKey
    val packageName: String,
)
