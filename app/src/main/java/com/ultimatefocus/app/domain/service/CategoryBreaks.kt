/**
 * Growing category breaks. When a timed session ends in "exit and block",
 * blocking only that app invites hopping to the next one in the same
 * category and back. For every tag of the app that is set to block together,
 * this blocks the whole tag: 15 minutes the first time, then 30, then 60 for
 * as long as the user keeps coming back soon after the previous break.
 *
 * "Soon" is measured from the end of the last break to the START of the
 * session that just ended, so a long session doesn't reset the streak.
 */
package com.ultimatefocus.app.domain.service

import com.ultimatefocus.app.domain.repository.BlockedTagRepository
import com.ultimatefocus.app.domain.repository.TagRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CategoryBreaks @Inject constructor(
    private val tagRepository: TagRepository,
    private val blockedTagRepository: BlockedTagRepository,
    private val clock: Clock,
) {

    /**
     * Blocks every block-together tag of [packageName]. Returns the longest
     * break started, in minutes, or null when no tag opted in.
     */
    suspend fun startFor(packageName: String, sessionStartedEpochMs: Long): Int? {
        val tags = tagRepository.observeTagsForApp(packageName).first()
            .filter { it.blockTogether }
        var longest: Int? = null
        for (tag in tags) {
            val level = nextLevel(tag.breakLevel, tag.lastBreakEndEpochMs, sessionStartedEpochMs)
            val minutes = BREAK_MINUTES[level - 1]
            val durationMs = minutes * 60_000L
            // Recorded first: tag rows are what the next escalation reads.
            tagRepository.recordBreak(tag.id, level, clock.now() + durationMs)
            blockedTagRepository.blockTagForMillis(tag.id, durationMs, "${minutes}m")
            longest = maxOf(longest ?: 0, minutes)
        }
        return longest
    }

    companion object {
        val BREAK_MINUTES: List<Int> = listOf(15, 30, 60)

        /** Staying away this long after a break starts the ladder over. */
        const val STREAK_WINDOW_MS: Long = 60 * 60_000L

        fun nextLevel(lastLevel: Int, lastBreakEndEpochMs: Long, sessionStartedEpochMs: Long): Int {
            val cameBackSoon = lastLevel > 0 &&
                sessionStartedEpochMs - lastBreakEndEpochMs <= STREAK_WINDOW_MS
            return if (cameBackSoon) (lastLevel + 1).coerceAtMost(BREAK_MINUTES.size) else 1
        }
    }
}
