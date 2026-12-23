package com.medchime.app.domain

import com.medchime.app.data.Dose
import com.medchime.app.data.Status
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** After the first ring the alarm rings again every [everyMinutes], [repeats] times. */
data class RingRules(val everyMinutes: Int = 5, val repeats: Int = 6) {
    val step: Duration get() = Duration.ofMinutes(everyMinutes.toLong())
}

val RING_LENGTH: Duration = Duration.ofMinutes(1)

enum class DoseState { TAKEN, SKIPPED, SNOOZED, DUE, MISSED, LATER }

/** When the current round of ringing began. Snoozing starts a new round. */
fun Dose.roundStart(zone: ZoneId): Instant? = snoozedUntil ?: planned?.atZone(zone)?.toInstant()

fun Dose.missedAt(zone: ZoneId, rules: RingRules): Instant? =
    roundStart(zone)?.plus(rules.step.multipliedBy(rules.repeats + 1L))

fun Dose.stateAt(now: Instant, zone: ZoneId, rules: RingRules): DoseState {
    when (status) {
        Status.TAKEN -> return DoseState.TAKEN
        Status.SKIPPED -> return DoseState.SKIPPED
        Status.PENDING -> Unit
    }
    val start = roundStart(zone) ?: return DoseState.LATER
    return when {
        now < start -> if (snoozedUntil != null) DoseState.SNOOZED else DoseState.LATER
        now >= start.plus(rules.step.multipliedBy(rules.repeats + 1L)) -> DoseState.MISSED
        else -> DoseState.DUE
    }
}

private fun Dose.currentRing(now: Instant, zone: ZoneId, rules: RingRules): Instant? {
    val start = roundStart(zone) ?: return null
    return start.plus(rules.step.multipliedBy(Duration.between(start, now).toMillis() / rules.step.toMillis()))
}

/** True when a ring has begun that was not played yet. A late alarm therefore still rings. */
fun Dose.shouldStartRinging(now: Instant, zone: ZoneId, rules: RingRules): Boolean {
    if (stateAt(now, zone, rules) != DoseState.DUE) return false
    val ring = currentRing(now, zone, rules) ?: return false
    return rungAt == null || rungAt < ring || rungAt > now
}

fun Dose.isRinging(now: Instant): Boolean =
    status == Status.PENDING && rungAt != null && now >= rungAt && now < rungAt.plus(RING_LENGTH)

data class Tick(val at: Instant, val rings: Boolean)

/** The next moment at which the app has to act for this dose. */
fun Dose.nextTick(now: Instant, zone: ZoneId, rules: RingRules): Tick? {
    val start = roundStart(zone) ?: return null
    return when (stateAt(now, zone, rules)) {
        DoseState.SNOOZED, DoseState.LATER -> Tick(start, rings = true)
        DoseState.DUE -> {
            val next = currentRing(now, zone, rules)?.plus(rules.step) ?: return null
            val nextRing = Tick(next, rings = next < start.plus(rules.step.multipliedBy(rules.repeats + 1L)))
            val quiet = rungAt?.plus(RING_LENGTH)?.takeIf { isRinging(now) }?.let { Tick(it, rings = false) }
            listOfNotNull(nextRing, quiet).minBy(Tick::at)
        }
        else -> null
    }
}
