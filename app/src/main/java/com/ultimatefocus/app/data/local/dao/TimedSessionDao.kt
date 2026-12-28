/** Room DAO for saved timed sessions; the whole set is replaced on each save. */
package com.ultimatefocus.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.ultimatefocus.app.data.local.entity.TimedSessionEntity

@Dao
interface TimedSessionDao {

    @Query("SELECT * FROM timed_sessions")
    suspend fun getAll(): List<TimedSessionEntity>

    @Insert
    suspend fun insertAll(entities: List<TimedSessionEntity>)

    @Query("DELETE FROM timed_sessions")
    suspend fun deleteAll()

    @Transaction
    suspend fun replaceAll(entities: List<TimedSessionEntity>) {
        deleteAll()
        insertAll(entities)
    }
}
