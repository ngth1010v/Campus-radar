package io.github.ngth1010v.campusradar.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class VnDateParserTest {
    private val anchor = LocalDate.of(2026, 12, 19) // a Saturday

    /** phrase → "start | end" where each side is yyyy-MM-dd[THH:mm] or "-". */
    private val cases = listOf(
        "14h00 ngày 25/12/2026" to "2026-12-25T14:00 | -",
        "14h ngày 25/12/2026" to "2026-12-25T14:00 | -",
        "14g30 ngày 25/12/2026" to "2026-12-25T14:30 | -",
        "14 giờ ngày 25/12/2026" to "2026-12-25T14:00 | -",
        "14 giờ 30 phút, ngày 25/12/2026" to "2026-12-25T14:30 | -",
        "lúc 8:00 ngày 25/12/2026" to "2026-12-25T08:00 | -",
        "8:00 - 11:30 ngày 25/12/2026" to "2026-12-25T08:00 | 2026-12-25T11:30",
        "từ 8:00 đến 11:30 ngày 25/12/2026" to "2026-12-25T08:00 | 2026-12-25T11:30",
        "từ 8h đến 11h30, ngày 22/12/2026" to "2026-12-22T08:00 | 2026-12-22T11:30",
        "8h tới 11h ngày 22/12/2026" to "2026-12-22T08:00 | 2026-12-22T11:00",
        "8h-11h30 ngày 22/12/2026" to "2026-12-22T08:00 | 2026-12-22T11:30",
        "8h – 11h30 ngày 22/12/2026" to "2026-12-22T08:00 | 2026-12-22T11:30",
        "13g30 – 16g30, 23/12/2026" to "2026-12-23T13:30 | 2026-12-23T16:30",
        "ngày 25/12/2026" to "2026-12-25 | -",
        "25-12-2026" to "2026-12-25 | -",
        "25.12.2026" to "2026-12-25 | -",
        "25/12/26" to "2026-12-25 | -",
        "ngày 25 tháng 12 năm 2026" to "2026-12-25 | -",
        "9 giờ, ngày 5 tháng 1 năm 2027" to "2027-01-05T09:00 | -",
        "ngày 25 tháng 12" to "2026-12-25 | -",
        "25/12" to "2026-12-25 | -",
        "25-12" to "2026-12-25 | -",
        "20/12" to "2026-12-20 | -",
        "19/12" to "2026-12-19 | -",
        "05/01" to "2027-01-05 | -",
        "1/1" to "2027-01-01 | -",
        "10/11" to "2027-11-10 | -",
        "10/11/2027" to "2027-11-10 | -",
        "03/02/2027" to "2027-02-03 | -",
        "Hạn đăng ký: 23g59 ngày 20/12" to "2026-12-20T23:59 | -",
        "Hạn chót 17h00 thứ Hai, 21/12/2026" to "2026-12-21T17:00 | -",
        "sáng thứ Bảy (26/12)" to "2026-12-26 | -",
        "Thứ Năm tuần sau" to "2026-12-24 | -",
        "từ 8:00 đến 11:30, Thứ Năm tuần sau" to "2026-12-24T08:00 | 2026-12-24T11:30",
        "thứ 5 tuần sau" to "2026-12-24 | -",
        "thứ Hai tuần tới" to "2026-12-21 | -",
        "Chủ nhật tuần sau" to "2026-12-27 | -",
        "Chủ nhật" to "2026-12-20 | -",
        "chủ nhật tuần này" to "2026-12-20 | -",
        "thứ Bảy" to "2026-12-19 | -",
        "thứ Sáu tuần này" to "2026-12-18 | -",
        "14h hôm nay" to "2026-12-19T14:00 | -",
        "9h sáng ngày mai" to "2026-12-20T09:00 | -",
        "2 giờ chiều ngày 22/12/2026" to "2026-12-22T14:00 | -",
        "7h tối 22/12/2026" to "2026-12-22T19:00 | -",
        "chiều 2h ngày 22/12/2026" to "2026-12-22T14:00 | -",
        "19h30 ngày 24/12/2026" to "2026-12-24T19:30 | -",
        "20-22/12/2026" to "2026-12-20 | 2026-12-22",
        "20 - 22/12/2026" to "2026-12-20 | 2026-12-22",
        "20-22/12" to "2026-12-20 | 2026-12-22",
        "từ ngày 20/12/2026 đến ngày 22/12/2026" to "2026-12-20 | 2026-12-22",
        "20/12/2026 - 22/12/2026" to "2026-12-20 | 2026-12-22",
        "Thời gian: 7h30, Chủ nhật, 27/12/2026" to "2026-12-27T07:30 | -",
        "Thời gian: 07:30 ngày 27/12/2026 (Chủ nhật)" to "2026-12-27T07:30 | -",
        "vào lúc 15:00, 31/12/2026" to "2026-12-31T15:00 | -",
        "0h00 ngày 01/01/2027" to "2027-01-01T00:00 | -",
        "29/02/2028" to "2028-02-29 | -",
        "Lich thi 08/01/2027 9h" to "2027-01-08T09:00 | -",
        "HOI THAO 14H00 NGAY 25/12/2026" to "2026-12-25T14:00 | -",
        "14h00, 25/12/2026" to "2026-12-25T14:00 | -",
        "ngày 25/12/2026, 14h00" to "2026-12-25T14:00 | -",
    )

    @Test
    fun tableOfPhrases() {
        val failures = cases.mapNotNull { (phrase, expected) ->
            val r = VnDateParser.parse(phrase, anchor)
            val got = if (r == null) "null" else {
                val s = if (r.time != null) r.start.toString() else r.date.toString()
                val e = when {
                    r.endTime != null -> r.end.toString()
                    r.endDate != null -> r.endDate.toString()
                    else -> "-"
                }
                "$s | $e"
            }
            if (got == expected) null else "\"$phrase\": expected $expected, got $got"
        }
        assertTrue("${failures.size}/${cases.size} failed:\n" + failures.joinToString("\n"), failures.isEmpty())
        assertTrue(cases.size >= 60)
    }

    @Test fun yearInferredFlag() {
        assertTrue(VnDateParser.parse("25/12", anchor)!!.yearInferred)
        assertFalse(VnDateParser.parse("25/12/2026", anchor)!!.yearInferred)
    }

    @Test fun yearRollover() {
        val r = VnDateParser.parse("05/01", LocalDate.of(2026, 12, 28))!!
        assertEquals(LocalDate.of(2027, 1, 5), r.date)
    }

    @Test fun relativeFlag() {
        assertTrue(VnDateParser.parse("Thứ Năm tuần sau", anchor)!!.relative)
        assertFalse(VnDateParser.parse("25/12/2026", anchor)!!.relative)
    }

    @Test fun weekdayMismatch() {
        // 25/12/2026 is a Friday.
        assertTrue(VnDateParser.parse("Thứ Năm 25/12/2026", anchor)!!.weekdayMismatch)
        assertFalse(VnDateParser.parse("Thứ Sáu 25/12/2026", anchor)!!.weekdayMismatch)
        assertTrue(VnDateParser.parse("14h ngày 25/12/2026 (Chủ nhật)", anchor)!!.weekdayMismatch)
        assertFalse(VnDateParser.parse("sáng thứ Bảy (26/12)", anchor)!!.weekdayMismatch)
        assertFalse(VnDateParser.parse("thứ 6, 25/12/2026", anchor)!!.weekdayMismatch)
    }

    @Test fun noDate() {
        assertNull(VnDateParser.parse("Hội thảo khoa học sinh viên", anchor))
        assertNull(VnDateParser.parse("Điểm trung bình 8.5", anchor))
        assertNull(VnDateParser.parse("32/13/2026", anchor))
        assertNull(VnDateParser.parse("31/02/2027", anchor))
        assertNull(VnDateParser.parse("Thư mời tham dự", anchor))
    }

    @Test fun timeNotInDate() {
        val r = VnDateParser.parse("ngày 25/12/2026", anchor)!!
        assertNull(r.time)
    }

    @Test fun findAllLines() {
        val text = "Hội thảo AI\nThời gian: 14h00 ngày 25/12/2026\nĐịa điểm: Hội trường A\nHạn đăng ký: 20/12"
        val all = VnDateParser.findAll(text, anchor)
        assertEquals(2, all.size)
        assertEquals(LocalDate.of(2026, 12, 20), all[1].second.date)
    }
}
