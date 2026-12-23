package com.medchime.app.domain

import com.medchime.app.data.Medicine
import java.time.Duration
import java.time.Instant

val MAX_WINDOW: Duration = Duration.ofHours(24)

/** Why logging another dose now looks wrong. Uses only limits the user typed in. */
class Warning(val last: Instant, val gapEnds: Instant?, val takenInWindow: Int, val max: Int?)

/**
 * [taken] are the other times this medicine was taken. They can also be after [at], when an older dose is logged late.
 * Null means nothing speaks against it.
 */
fun Medicine.warningFor(at: Instant, taken: List<Instant>): Warning? {
    val gap = minGapMinutes?.let { Duration.ofMinutes(it.toLong()) }
    val tooClose = taken.filter { gap != null && Duration.between(it, at).abs() < gap }.maxOrNull()
    // Every 24 hours that would hold the new dose.
    val count = (taken.filter { it > at && it < at.plus(MAX_WINDOW) } + at)
        .maxOf { end -> taken.count { it > end.minus(MAX_WINDOW) && it <= end } }
    val max = dailyMax?.takeIf { count >= it }
    val last = tooClose ?: taken.maxOrNull() ?: return null
    if (tooClose == null && max == null) return null
    return Warning(last, tooClose?.plus(gap), count, max)
}
