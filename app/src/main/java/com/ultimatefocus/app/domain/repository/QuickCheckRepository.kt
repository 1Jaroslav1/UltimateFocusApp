/**
 * Quick checks: a deliberate, rationed way through a block for something
 * important. PASSES_PER_DAY passes of PASS_MINUTES each, shared across all
 * apps, with a longer wait before each one. A pass cannot be extended, and
 * the block resumes by itself when it ends.
 *
 * The wait itself is enforced by QuickCheckViewModel; this repository is the
 * last line of defense for the allowance and the excluded apps.
 */
package com.ultimatefocus.app.domain.repository

import kotlinx.coroutines.flow.Flow

interface QuickCheckRepository {

    /** Packages with a running pass; re-emits when one ends. */
    fun observeActivePackages(): Flow<Set<String>>

    suspend fun hasActivePass(packageName: String): Boolean

    /** Passes left until the next 05:00. */
    suspend fun passesLeft(): Int

    /** Uses up a pass. False when none are left or the app is excluded. */
    suspend fun startPass(packageName: String): Boolean

    fun observeExcluded(): Flow<Set<String>>

    suspend fun setExcluded(packageName: String, excluded: Boolean)

    companion object {
        const val PASSES_PER_DAY: Int = 2
        const val PASS_MINUTES: Int = 5

        /** A late evening is one evening: the allowance resets at 05:00. */
        const val DAY_START_HOUR: Int = 5

        fun waitMsFor(passesLeft: Int): Long =
            if (passesLeft >= PASSES_PER_DAY) 30_000L else 120_000L
    }
}
