/** Room DAO for Quick check passes and the apps excluded from them. */
package com.ultimatefocus.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import com.ultimatefocus.app.data.local.entity.QuickCheckExcludedAppEntity
import com.ultimatefocus.app.data.local.entity.QuickCheckPassEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface QuickCheckDao {

    @Query("SELECT * FROM quick_check_passes")
    fun observePasses(): Flow<List<QuickCheckPassEntity>>

    @Query("SELECT COUNT(*) FROM quick_check_passes WHERE startedEpochMs >= :sinceMs")
    suspend fun countSince(sinceMs: Long): Int

    @Query(
        "SELECT EXISTS(SELECT 1 FROM quick_check_passes " +
            "WHERE packageName = :packageName AND endsEpochMs > :nowMs)",
    )
    suspend fun hasActivePass(packageName: String, nowMs: Long): Boolean

    @Insert
    suspend fun insertPass(entity: QuickCheckPassEntity)

    @Query("DELETE FROM quick_check_passes WHERE startedEpochMs < :beforeMs")
    suspend fun deletePassesBefore(beforeMs: Long)

    @Query("SELECT packageName FROM quick_check_excluded_apps")
    fun observeExcluded(): Flow<List<String>>

    @Upsert
    suspend fun exclude(entity: QuickCheckExcludedAppEntity)

    @Query("DELETE FROM quick_check_excluded_apps WHERE packageName = :packageName")
    suspend fun include(packageName: String)
}
