package com.medchime.app.domain

import com.medchime.app.DAY
import com.medchime.app.MANILA
import com.medchime.app.at
import com.medchime.app.data.Form
import com.medchime.app.data.Pattern
import com.medchime.app.data.Status
import com.medchime.app.dose
import com.medchime.app.manila
import com.medchime.app.medicine
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    private val rules = RingRules(5, 6)

    // Schedule

    @Test
    fun `daily doses are planned after the start and up to the end`() {
        val two = medicine(8, 20)
        assertEquals(listOf(at(20)), two.plannedBetween(at(8), at(20)))
        assertEquals(listOf(at(8), at(20)), two.plannedBetween(at(7, 59), at(23)))
        assertEquals(emptyList<Any>(), two.plannedBetween(at(20), at(8)))
        assertEquals(at(8, day = DAY.plusDays(1)), two.nextPlanned(at(20)))
    }

    @Test
    fun `midnight dose belongs to the new day`() {
        val midnight = medicine(0)
        assertEquals(listOf(DAY.plusDays(1).atStartOfDay()), midnight.plannedBetween(at(23, 59), at(0, 1, DAY.plusDays(1))))
    }

    @Test
    fun `weekdays, intervals, start and end are kept`() {
        val weekly = medicine(8).copy(pattern = Pattern.WEEKDAYS, weekdays = setOf(DayOfWeek.MONDAY))
        assertEquals(at(8, day = DAY.plusDays(4)), weekly.nextPlanned(at(0)))
        val third = medicine(8).copy(pattern = Pattern.INTERVAL, intervalDays = 3, startDay = DAY)
        assertEquals(listOf(DAY, DAY.plusDays(3), DAY.plusDays(6)), (0L..8).map(DAY::plusDays).filter(third::isDueOn))
        val course = medicine(8).copy(startDay = DAY, endDay = DAY.plusDays(1))
        assertEquals(2, course.plannedBetween(at(0, day = DAY.minusDays(5)), at(0, day = DAY.plusDays(9))).size)
        assertNull(course.nextPlanned(at(9, day = DAY.plusDays(1))))
        assertNull(medicine().copy(pattern = Pattern.AS_NEEDED).nextPlanned(at(0)))
    }

    // Ringing

    @Test
    fun `dose goes from later to due to missed`() {
        val states = listOf(at(7, 59) to DoseState.LATER, at(8) to DoseState.DUE, at(8, 34) to DoseState.DUE, at(8, 35) to DoseState.MISSED)
        states.forEach { (time, state) -> assertEquals("$time", state, dose().stateAt(time.manila(), MANILA, rules)) }
        assertEquals(DoseState.TAKEN, dose().copy(status = Status.TAKEN).stateAt(at(12).manila(), MANILA, rules))
    }

    @Test
    fun `rings seven times in all, five minutes apart`() {
        var dose = dose()
        val rings = (0L..60 * 60).step(20).map { at(7, 55).plusSeconds(it) }.filter { time ->
            dose.shouldStartRinging(time.manila(), MANILA, rules).also { if (it) dose = dose.copy(rungAt = time.manila()) }
        }
        assertEquals(listOf(0, 5, 10, 15, 20, 25, 30).map { at(8, it) }, rings)
    }

    @Test
    fun `late alarm still rings, and a ring lasts a minute`() {
        assertTrue(dose().shouldStartRinging(at(8, 3).manila(), MANILA, rules))
        val rung = dose().copy(rungAt = at(8, 3).manila())
        assertTrue(rung.isRinging(at(8, 3).plusSeconds(59).manila()))
        assertFalse(rung.isRinging(at(8, 4).manila()))
        assertFalse(rung.shouldStartRinging(at(8, 4).manila(), MANILA, rules))
        assertTrue(rung.shouldStartRinging(at(8, 5).manila(), MANILA, rules))
    }

    @Test
    fun `snooze starts a new round`() {
        val snoozed = dose().copy(rungAt = at(8).manila(), snoozedUntil = at(8, 12).manila())
        assertEquals(DoseState.SNOOZED, snoozed.stateAt(at(8, 11).manila(), MANILA, rules))
        assertFalse(snoozed.shouldStartRinging(at(8, 11).manila(), MANILA, rules))
        assertTrue(snoozed.shouldStartRinging(at(8, 12).manila(), MANILA, rules))
        assertEquals(DoseState.DUE, snoozed.stateAt(at(8, 46).manila(), MANILA, rules))
        assertEquals(DoseState.MISSED, snoozed.stateAt(at(8, 47).manila(), MANILA, rules))
    }

    @Test
    fun `next tick stops the sound, rings again, then marks missed`() {
        val rung = dose().copy(rungAt = at(8).manila())
        assertEquals(Tick(at(8, 1).manila(), rings = false), rung.nextTick(at(8).plusSeconds(1).manila(), MANILA, rules))
        assertEquals(Tick(at(8, 5).manila(), rings = true), rung.nextTick(at(8, 2).manila(), MANILA, rules))
        assertEquals(Tick(at(8, 35).manila(), rings = false), dose().copy(rungAt = at(8, 30).manila()).nextTick(at(8, 32).manila(), MANILA, rules))
        assertNull(rung.nextTick(at(9).manila(), MANILA, rules))
    }

    @Test
    fun `no repeats means one ring`() {
        val once = RingRules(5, 0)
        assertEquals(DoseState.DUE, dose().stateAt(at(8, 4).manila(), MANILA, once))
        assertEquals(DoseState.MISSED, dose().stateAt(at(8, 5).manila(), MANILA, once))
    }

    @Test
    fun `time that does not exist when clocks change still rings`() {
        val berlin = ZoneId.of("Europe/Berlin")
        val gap = dose(java.time.LocalDate.of(2027, 3, 28).atTime(2, 30)) // Clocks jump from 2:00 to 3:00.
        val start = assertNotNull(gap.roundStart(berlin)).let { gap.roundStart(berlin)!! }
        assertEquals(LocalTime.of(3, 30), start.atZone(berlin).toLocalTime())
        assertTrue(gap.shouldStartRinging(start, berlin, rules))
    }

    // Double-dose guard

    @Test
    fun `gap warns until it ends`() {
        val spaced = medicine().copy(minGapMinutes = 240)
        val taken = listOf(at(14, 10).manila())
        val warning = spaced.warningFor(at(16).manila(), taken)!!
        assertEquals(at(18, 10).manila(), warning.gapEnds)
        assertNull(warning.max)
        assertNull(spaced.warningFor(at(18, 10).manila(), taken))
    }

    @Test
    fun `maximum counts the last 24 hours, also across midnight`() {
        val limited = medicine().copy(dailyMax = 2)
        val taken = listOf(at(20, day = DAY.minusDays(1)).manila(), at(23, day = DAY.minusDays(1)).manila())
        assertEquals(2, limited.warningFor(at(8).manila(), taken)!!.max)
        assertNull(limited.warningFor(at(20).manila(), taken))
    }

    @Test
    fun `older dose logged late is checked against newer ones`() {
        val limited = medicine().copy(minGapMinutes = 240, dailyMax = 2)
        assertEquals(at(15).manila(), limited.warningFor(at(10).manila(), listOf(at(11).manila()))!!.gapEnds)
        assertEquals(2, limited.warningFor(at(6).manila(), listOf(at(11).manila(), at(20).manila()))!!.max)
    }

    @Test
    fun `picked time lands on the right day`() {
        val tomorrow = DAY.plusDays(1)
        val yesterday = DAY.minusDays(1)
        listOf(
            Triple(at(8), LocalTime.of(21, 0), at(22)) to at(21), // Much later the same day.
            Triple(at(8), LocalTime.of(6, 30), at(9)) to at(6, 30),
            Triple(at(23, 50), LocalTime.of(0, 10), at(0, 20, tomorrow)) to at(0, 10, tomorrow),
            Triple(at(0, 5), LocalTime.of(23, 55), at(0, 20)) to at(23, 55, yesterday),
            Triple(at(20), LocalTime.of(7, 0), at(8, 0, tomorrow)) to at(7, 0, tomorrow), // Logged the next morning.
            Triple(at(20), LocalTime.of(10, 0), at(21)) to at(10), // Ten hours early.
        ).forEach { (input, expected) ->
            val (planned, picked, now) = input
            assertEquals("$input", expected.manila(), com.medchime.app.ui.screens.takenInstant(dose(planned), picked, MANILA, now.manila()))
        }
    }

    @Test
    fun `no limits or no earlier dose means no warning`() {
        assertNull(medicine().warningFor(at(8).manila(), listOf(at(7, 59).manila())))
        assertNull(medicine().copy(minGapMinutes = 60, dailyMax = 1).warningFor(at(8).manila(), emptyList()))
    }

    // Stock

    @Test
    fun `stock is shown in days, or in pieces when needed`() {
        assertEquals(StockLeft("14 days left", false), medicine(8, 20).copy(stock = 28.0).stockLeft())
        assertEquals(StockLeft("1 day left", true), medicine(8).copy(stock = 1.5).stockLeft())
        assertEquals(StockLeft("28 days left", false), medicine(8).copy(stock = 4.0, pattern = Pattern.WEEKDAYS, weekdays = setOf(DayOfWeek.MONDAY)).stockLeft())
        assertEquals(StockLeft("6.5 left", true), medicine().copy(stock = 6.5, pattern = Pattern.AS_NEEDED).stockLeft())
        assertNull(medicine(8).stockLeft())
    }

    // Day view and report

    @Test
    fun `today is split into earlier, due and later without doubles`() {
        val metformin = medicine(8, 13, 20).copy(id = 1, doneUntil = at(13, 1))
        val saved = listOf(
            dose(at(8), 1).copy(status = Status.TAKEN, answeredAt = at(8, 4).manila()), dose(at(13), 2),
            dose(at(20), 3).copy(status = Status.TAKEN, answeredAt = at(12).manila()), // Taken early.
        )
        val today = buildToday(at(13, 1).manila(), MANILA, saved, listOf(metformin), rules, null)
        assertEquals(listOf(1L, 3L), today.earlier.map { it.dose.id })
        assertEquals(listOf(2L), today.due.single().items.map { it.dose.id })
        assertEquals(emptyList<DoseItem>(), today.later)
    }

    @Test
    fun `dose from before midnight keeps ringing after it`() {
        val late = dose(at(23, 50, DAY.minusDays(1)))
        val today = buildToday(at(0, 5).manila(), MANILA, listOf(late), listOf(medicine(23).copy(id = 1)), rules, null)
        assertEquals(1, today.due.size)
        assertEquals(0, buildToday(at(9).manila(), MANILA, listOf(late), emptyList(), rules, null).earlier.size)
    }

    @Test
    fun `people never mix`() {
        val medicines = listOf(medicine(20).copy(id = 1), medicine(20, profileId = 2).copy(id = 2), medicine(profileId = 2).copy(id = 3, pattern = Pattern.AS_NEEDED))
        val two = buildToday(at(12).manila(), MANILA, listOf(dose(at(11, 50)), dose(at(11, 50), 2).copy(profileId = 2)), medicines, rules, 2)
        assertEquals(listOf(2L), two.due.map { it.profileId })
        assertEquals(listOf(2L), two.later.map { it.dose.medicineId })
        assertEquals(listOf(3L), two.asNeeded.map { it.id })
        assertEquals(2, buildToday(at(12).manila(), MANILA, listOf(dose(at(11, 50)), dose(at(11, 50), 2).copy(profileId = 2)), medicines, rules, null).due.size)
    }

    @Test
    fun `report counts match the doses`() {
        val doses = listOf(
            dose(at(8), 1).copy(status = Status.TAKEN), dose(at(9), 2), dose(at(10), 3).copy(status = Status.SKIPPED, note = "felt unwell"),
            dose(at(8, day = DAY.minusDays(9)), 4), // Out of range.
            dose(at(11), 5).copy(medicineId = 2, name = "Paracetamol", planned = null, status = Status.TAKEN, answeredAt = at(11).manila(), form = Form.CAPSULE),
        )
        val report = buildReport("Ana", DAY.minusDays(1), DAY, doses, at(20).manila(), MANILA, rules)
        assertEquals(Totals(1, 1, 1), report.lines[0].totals)
        assertNull(report.lines[1].totals)
        assertEquals(1, report.lines[1].asNeededCount)
        assertEquals(listOf(2L, 3L), report.events.map { it.dose.id })
    }

    @Test
    fun `amounts are written without spare zeros`() {
        assertEquals(listOf("1", "0.5", "2.25", "100"), listOf(1.0, 0.5, 2.25, 100.0).map(::amountText))
    }
}
