/**
 * Domain model representing a single user-created tag. Wraps an immutable
 * id + name + TagColor. Cap of 10 tags per user (MAX_TAGS) and 5 tags per
 * app (MAX_TAGS_PER_APP) is enforced by TagRepository.
 * When blockTogether is on, a timed session ending in "exit and block" for
 * one app of the tag blocks every app of the tag (see CategoryBreaks).
 * Covers: ULT-72, ULT-73
 */
package com.ultimatefocus.app.domain.model

const val MAX_TAGS: Int = 10
const val MAX_TAGS_PER_APP: Int = 5

data class Tag(
    val id: Long,
    val name: String,
    val color: TagColor,
    val blockTogether: Boolean = false,
    /** 1-based step of the last break; 0 = none yet. */
    val breakLevel: Int = 0,
    val lastBreakEndEpochMs: Long = 0L,
)
