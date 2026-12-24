/** In-memory test double for QuickCheckRepository with settable passes. */
package com.ultimatefocus.app.domain.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class FakeQuickCheckRepository(var left: Int = 2) : QuickCheckRepository {

    val active = MutableStateFlow<Set<String>>(emptySet())
    val excluded = MutableStateFlow<Set<String>>(emptySet())

    override fun observeActivePackages(): Flow<Set<String>> = active

    override suspend fun hasActivePass(packageName: String): Boolean = packageName in active.value

    override suspend fun passesLeft(): Int = left

    override suspend fun startPass(packageName: String): Boolean {
        if (left == 0 || packageName in excluded.value) return false
        left--
        active.value += packageName
        return true
    }

    override fun observeExcluded(): Flow<Set<String>> = excluded

    override suspend fun setExcluded(packageName: String, excluded: Boolean) {
        if (excluded) this.excluded.value += packageName else this.excluded.value -= packageName
    }
}
