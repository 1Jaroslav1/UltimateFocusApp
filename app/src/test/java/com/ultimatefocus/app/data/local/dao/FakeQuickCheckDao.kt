/** In-memory stand-in for QuickCheckDao used by JVM unit tests. */
package com.ultimatefocus.app.data.local.dao

import com.ultimatefocus.app.data.local.entity.QuickCheckExcludedAppEntity
import com.ultimatefocus.app.data.local.entity.QuickCheckPassEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class FakeQuickCheckDao : QuickCheckDao {

    private val passes = MutableStateFlow<List<QuickCheckPassEntity>>(emptyList())
    private val excluded = MutableStateFlow<List<String>>(emptyList())

    override fun observePasses(): Flow<List<QuickCheckPassEntity>> = passes

    override suspend fun countSince(sinceMs: Long): Int =
        passes.value.count { it.startedEpochMs >= sinceMs }

    override suspend fun hasActivePass(packageName: String, nowMs: Long): Boolean =
        passes.value.any { it.packageName == packageName && it.endsEpochMs > nowMs }

    override suspend fun insertPass(entity: QuickCheckPassEntity) {
        passes.value += entity
    }

    override suspend fun deletePassesBefore(beforeMs: Long) {
        passes.value = passes.value.filter { it.startedEpochMs >= beforeMs }
    }

    override fun observeExcluded(): Flow<List<String>> = excluded

    override suspend fun exclude(entity: QuickCheckExcludedAppEntity) {
        excluded.value = (excluded.value + entity.packageName).distinct()
    }

    override suspend fun include(packageName: String) {
        excluded.value -= packageName
    }
}
