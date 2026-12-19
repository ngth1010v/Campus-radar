package io.github.ngth1010v.campusradar.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

class CalendarLayoutTest {
    private val day = LocalDate.of(2026, 12, 26)
    private fun at(h: Int, m: Int = 0, d: LocalDate = day) = d.atTime(h, m)
    private fun item(id: Long, s: LocalDateTime, e: LocalDateTime) = CalItem(id, "e$id", s, e, false, false, true)

    @Test
    fun monthGridStartsMondayAndCoversMonth() {
        val weeks = CalendarLayout.monthWeeks(YearMonth.of(2026, 12))
        assertEquals(LocalDate.of(2026, 11, 30), weeks.first())
        assertEquals(LocalDate.of(2026, 12, 28), weeks.last())
        assertEquals(5, weeks.size)
    }

    @Test
    fun itemsOfAddsDefaultLengthAndDeadlineMarker() {
        val items = CalendarLayout.itemsOf(1, "x", at(14), null, false, at(23, 59, day.minusDays(2)), going = true)
        assertEquals(at(16), items[0].end)
        assertEquals(at(23, 29, day.minusDays(2)), items[1].start)
        assertEquals(true, items[1].deadline)
    }

    @Test
    fun overlappingItemsGetLanesAndClusterWidth() {
        val p = CalendarLayout.piecesOn(
            listOf(item(1, at(9), at(11)), item(2, at(10), at(12)), item(3, at(11), at(12)), item(4, at(13), at(14))),
            day,
        ).associateBy { it.item.eventId }
        assertEquals(0 to 2, p.getValue(1).lane to p.getValue(1).lanes)
        assertEquals(1 to 2, p.getValue(2).lane to p.getValue(2).lanes)
        assertEquals(0 to 2, p.getValue(3).lane to p.getValue(3).lanes) // reuses lane 0 after item 1 ends
        assertEquals(0 to 1, p.getValue(4).lane to p.getValue(4).lanes)
    }

    @Test
    fun multiDayItemIsClippedPerDay() {
        val overnight = item(1, at(22), at(2, 0, day.plusDays(1)))
        assertEquals(22 * 60 to 24 * 60, CalendarLayout.piecesOn(listOf(overnight), day).single().let { it.startMin to it.endMin })
        assertEquals(0 to 120, CalendarLayout.piecesOn(listOf(overnight), day.plusDays(1)).single().let { it.startMin to it.endMin })
        assertEquals(1, CalendarLayout.onDay(listOf(overnight), day.plusDays(1)).size)
        assertEquals(0, CalendarLayout.onDay(listOf(overnight), day.plusDays(2)).size)
    }

    @Test
    fun zoomStopsAtTenMinutesAndStaysInsideTheDay() {
        val (s, span) = CalendarLayout.transform(0f, 1440f, 1000f, 0.5f, 0f)
        assertEquals(10f, span)
        assertEquals(715f, s)
        val (s2, _) = CalendarLayout.transform(1400f, 40f, 1f, 0f, -5f)
        assertEquals(1400f, s2) // pan past the end clamps
    }

    @Test
    fun regrowKeepsMinutesPerPixelAndTheTimesOnScreen() {
        // 600 px for 08:00-14:00 (100 px/h); the top moves up 100 px and the grid grows to 700 px.
        val (s, span) = CalendarLayout.regrow(480f, 360f, 600f, 700f, 100f)
        assertEquals(420f, s) // one hour more shows above
        assertEquals(420f, span)
        // And back.
        assertEquals(480f to 360f, CalendarLayout.regrow(s, span, 700f, 600f, -100f))
        // From the top of the day the new start falls before midnight; clamping pins it there.
        val (s0, span0) = CalendarLayout.regrow(0f, 1440f, 600f, 700f, 100f)
        assertEquals(-240f, s0)
        assertEquals(0f to 1440f, CalendarLayout.clampWindow(s0, span0))
    }
}
