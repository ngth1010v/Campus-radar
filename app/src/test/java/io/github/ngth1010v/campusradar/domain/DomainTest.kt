package io.github.ngth1010v.campusradar.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class UrlCanonicalizerTest {
    private fun c(s: String) = UrlCanonicalizer.canonicalize(s)

    @Test fun lowercasesSchemeAndHost() = assertEquals("https://uit.edu.vn/Tin-Tuc", c("HTTPS://UIT.EDU.VN/Tin-Tuc"))
    @Test fun dropsFragment() = assertEquals("https://a.vn/x", c("https://a.vn/x#top"))
    @Test fun dropsTracking() = assertEquals("https://a.vn/x?id=3", c("https://a.vn/x?utm_source=fb&id=3&fbclid=abc"))
    @Test fun sortsQuery() = assertEquals("https://a.vn/x?a=1&b=2", c("https://a.vn/x?b=2&a=1"))
    @Test fun stripsTrailingSlash() = assertEquals("https://a.vn/news", c("https://a.vn/news/"))
    @Test fun rootHasNoSlash() = assertEquals("https://a.vn", c("https://a.vn/"))
    @Test fun addsScheme() = assertEquals("https://a.vn/x", c("a.vn/x"))
    @Test fun defaultPort() = assertEquals("https://a.vn/x", c("https://a.vn:443/x"))
    @Test fun keepsOtherPort() = assertEquals("http://a.vn:8080/x", c("http://a.vn:8080/x"))
    @Test fun decodesUnreserved() = assertEquals("https://a.vn/abc", c("https://a.vn/%61bc"))
    @Test fun keepsReservedEscapes() = assertEquals("https://a.vn/a%2Fb", c("https://a.vn/a%2fb"))
    @Test fun rejectsOtherSchemes() { assertNull(c("javascript:alert(1)")); assertNull(c("mailto:a@b.vn")) }
    @Test fun resolvesRelative() = assertEquals("https://a.vn/news/1", UrlCanonicalizer.canonicalize("../news/1", "https://a.vn/x/y"))
    @Test fun dropsSessionParams() = assertEquals("https://a.vn/x", c("https://a.vn/x?PHPSESSID=1234"))
    @Test fun registrable() {
        assertEquals("uit.edu.vn", UrlCanonicalizer.registrableDomain("student.uit.edu.vn"))
        assertEquals("example.com", UrlCanonicalizer.registrableDomain("www.example.com"))
        assertEquals("hcmus.edu.vn", UrlCanonicalizer.registrableDomain("hcmus.edu.vn"))
    }
}

class TextTest {
    @Test fun foldRemovesDiacritics() = assertEquals("hoi thao doi moi", TextNormalizer.fold("Hội thảo Đổi mới"))
    @Test fun viewCounterDoesNotChangeHash() =
        assertEquals(ContentHasher.ofText("Thông báo hội thảo\nLượt xem: 123"), ContentHasher.ofText("Thông báo hội thảo\nLượt xem: 456"))
    @Test fun agoDoesNotChangeHash() =
        assertEquals(ContentHasher.ofText("Tin mới 5 phút trước"), ContentHasher.ofText("Tin mới 2 giờ trước"))
    @Test fun whitespaceDoesNotChangeHash() = assertEquals(ContentHasher.ofText("a  b\n\n c"), ContentHasher.ofText("a b c"))
    @Test fun contentChangeChangesHash() = assertNotEquals(ContentHasher.ofText("14h ngày 25/12"), ContentHasher.ofText("15h ngày 25/12"))
    @Test fun todayRemoved() {
        val today = LocalDate.of(2026, 12, 19)
        assertEquals(ContentHasher.ofText("Hôm nay 19/12/2026 tin", today), ContentHasher.ofText("Hôm nay  tin", today))
    }
    @Test fun tokenRemoved() = assertEquals(
        ContentHasher.ofText("x csrf a8f9e0b1c2d3e4f5a6b7c8d9e0f1a2b3c4d5"), ContentHasher.ofText("x csrf 0000e0b1c2d3e4f5a6b7c8d9e0f1a2b3ffff"))
    @Test fun linksOrderInsensitive() = assertEquals(ContentHasher.ofLinks(listOf("a", "b")), ContentHasher.ofLinks(listOf("b", "a")))
    @Test fun invisibleStripped() = assertEquals("ab", TextNormalizer.stripInvisible("a\u200Bb\u202E"))
    @Test fun titleNorm() = assertEquals("hoi thao ai 2026", TextNormalizer.titleNorm("Hội thảo: AI – 2026!"))
}

class PreFilterTest {
    private val f = PreFilter(PreFilter.DEFAULT_INCLUDE, emptyList())

    @Test fun matchesWithoutDiacritics() = assertTrue(f.matches("HOI THAO khoa hoc"))
    @Test fun matchesWithDiacritics() = assertTrue(f.matches("Hội thảo khoa học"))
    @Test fun matchesInText() = assertTrue(f.matches("Tin tức", "Sinh viên đăng ký trước ngày 20/12"))
    @Test fun noMatch() = assertFalse(f.matches("Chúc mừng năm mới", "Ban giám hiệu gửi lời chúc"))
    @Test fun wordBoundary() = assertFalse(f.matches("Thanh niên Hà Nội", "")) // "han" must not match "thanh"
    @Test fun listTitlesSkipped() {
        assertFalse(f.matches("Danh sách sinh viên đăng ký hội thảo"))
        assertFalse(f.matches("Kết quả cuộc thi"))
    }
    @Test fun excludeWins() = assertFalse(PreFilter(PreFilter.DEFAULT_INCLUDE, listOf("tuyển sinh")).matches("Thông báo tuyển sinh 2027"))
    @Test fun onlyFirst1000Chars() = assertFalse(f.matches("Tin", "x ".repeat(600) + "hội thảo"))
    @Test fun parseKeywords() = assertEquals(listOf("a", "b c"), PreFilter.parseKeywords(" a, b c ,,"))
}

class RedactorTest {
    @Test fun emails() = assertEquals("Liên hệ [email]", Redactor.redact("Liên hệ abc.d@uit.edu.vn"))
    @Test fun phones() {
        assertEquals("Gọi [phone]", Redactor.redact("Gọi 0912345678"))
        assertEquals("Gọi [phone]", Redactor.redact("Gọi 0912 345 678"))
        assertEquals("Gọi [phone]", Redactor.redact("Gọi +84912345678"))
    }
    @Test fun studentIds() = assertEquals("SV [id] dự thi", Redactor.redact("SV 21520001 dự thi"))
    @Test fun datesKept() = assertEquals("ngày 25/12/2026", Redactor.redact("ngày 25/12/2026"))
    @Test fun nameTableTruncated() {
        val rows = (1..30).joinToString("\n") { "$it | Nguyễn Văn An | CNTT" }
        val out = Redactor.redact("STT | Họ và tên | Lớp\n$rows")
        assertTrue(out.contains("rows removed"))
        assertTrue(out.lines().size < 10)
    }
    @Test fun scheduleTableKept() {
        val rows = (1..30).joinToString("\n") { "Môn $it | 25/12/2026 | Phòng B$it" }
        assertFalse(Redactor.redact(rows).contains("rows removed"))
    }
}

class ExtractionContractTest {
    private val ok = """{"kind":"EVENTS","events":[{"title":"Hội thảo AI","start_local":"2026-12-25T14:00","end_local":null,
        "start_source":"14h00 ngày 25/12/2026","location":"Hội trường A","registration_deadline_local":null,
        "registration_deadline_source":null,"registration_link_index":1,"confidence":0.9,"ambiguities":[]}]}"""

    @Test fun parsesValid() {
        val p = ExtractionContract.parse(ok) as ExtractionContract.Parsed.Ok
        assertEquals(1, p.extraction.events.size)
        assertEquals("2026-12-25T14:00", p.extraction.events[0].startLocal)
        assertEquals(1, p.extraction.events[0].linkIndex)
    }
    @Test fun stripsFences() = assertTrue(ExtractionContract.parse("```json\n$ok\n```") is ExtractionContract.Parsed.Ok)
    @Test fun malformed() = assertTrue(ExtractionContract.parse("{\"kind\":") is ExtractionContract.Parsed.Invalid)
    @Test fun notObject() = assertTrue(ExtractionContract.parse("[1,2]") is ExtractionContract.Parsed.Invalid)
    @Test fun extraFieldsIgnored() = assertTrue(ExtractionContract.parse(ok.replace("\"kind\"", "\"extra\":1,\"kind\"")) is ExtractionContract.Parsed.Ok)
    @Test fun badKind() = assertTrue(ExtractionContract.parse(ok.replace("EVENTS", "PARTY")) is ExtractionContract.Parsed.Invalid)
    @Test fun badDate() {
        val p = ExtractionContract.parse(ok.replace("2026-12-25T14:00", "25/12/2026 14h")) as ExtractionContract.Parsed.Invalid
        assertTrue(p.errors.any { "start_local" in it })
    }
    @Test fun stringLinkIndexRejected() = assertTrue(ExtractionContract.parse(ok.replace("\"registration_link_index\":1", "\"registration_link_index\":\"https://evil\"")) is ExtractionContract.Parsed.Invalid)
    @Test fun confidenceRange() = assertTrue(ExtractionContract.parse(ok.replace("0.9", "7")) is ExtractionContract.Parsed.Invalid)
    @Test fun notAnEventDropsEvents() {
        val p = ExtractionContract.parse(ok.replace("\"EVENTS\"", "\"NOT_AN_EVENT\"")) as ExtractionContract.Parsed.Ok
        assertTrue(p.extraction.events.isEmpty())
    }
    @Test fun capsEventsAndTitle() {
        val ev = """{"title":"${"x".repeat(500)}","start_local":null,"end_local":null,"start_source":null,"location":null,"registration_deadline_local":null,"registration_deadline_source":null,"registration_link_index":null,"confidence":0.5,"ambiguities":["WHATEVER"]}"""
        val p = ExtractionContract.parse("""{"kind":"EVENTS","events":[${List(9) { ev }.joinToString(",")}]}""") as ExtractionContract.Parsed.Ok
        assertEquals(5, p.extraction.events.size)
        assertEquals(200, p.extraction.events[0].title.length)
        assertEquals(listOf(Ambiguity.OTHER), p.extraction.events[0].ambiguities)
    }
    @Test fun schemaIsJson() = assertTrue(ExtractionContract.SCHEMA.startsWith("{") && "registration_link_index" in ExtractionContract.SCHEMA)
}

class EventValidatorTest {
    private val input = AnnouncementInput(
        url = "https://a.vn/1", title = "Hội thảo AI",
        publishedAt = LocalDate.of(2026, 12, 19),
        links = listOf("https://a.vn/form", "mailto:x@a.vn"),
        text = "Thời gian: 14h00 ngày 25/12/2026 tại Hội trường A. Hạn đăng ký: 23g59 ngày 20/12. Thứ Năm 25/12/2026.",
        fetchedOn = LocalDate.of(2026, 12, 19),
    )
    private fun ev(
        start: String? = "2026-12-25T14:00", src: String? = "14h00 ngày 25/12/2026", loc: String? = "Hội trường A",
        conf: Double = 0.9, link: Int? = 1, end: String? = null, dl: String? = null, dlSrc: String? = null,
        amb: List<Ambiguity> = emptyList(), title: String = "Hội thảo AI",
    ) = ExtractedEvent(title, start, end, src, loc, dl, dlSrc, link, conf, amb)

    @Test fun cleanEventPasses() {
        val v = EventValidator.validate(ev(), input)
        assertTrue(v.reasons.toString(), v.reasons.isEmpty())
        assertEquals(LocalDateTime.of(2026, 12, 25, 14, 0), v.fields.start)
        assertEquals("https://a.vn/form", v.fields.regUrl)
    }
    @Test fun lowConfidence() = assertTrue(CheckReason.LOW_CONFIDENCE in EventValidator.validate(ev(conf = 0.5), input).reasons)
    @Test fun mismatchWithSource() = assertTrue(CheckReason.DATE_MISMATCH in EventValidator.validate(ev(start = "2026-12-26T14:00"), input).reasons)
    @Test fun timeMismatch() = assertTrue(CheckReason.DATE_MISMATCH in EventValidator.validate(ev(start = "2026-12-25T15:00"), input).reasons)
    @Test fun invented() = assertTrue(CheckReason.SOURCE_TEXT_MISSING in EventValidator.validate(ev(src = "15h ngày 26/12/2026", start = "2026-12-26T15:00"), input).reasons)
    @Test fun weekdayMismatch() = assertTrue(CheckReason.WEEKDAY_MISMATCH in EventValidator.validate(ev(src = "Thứ Năm 25/12/2026", start = "2026-12-25"), input).reasons)
    @Test fun outOfRange() = assertTrue(CheckReason.DATE_OUT_OF_RANGE in EventValidator.validate(ev(start = "2029-01-01T10:00", src = null), input).reasons)
    @Test fun endBeforeStart() = assertTrue(CheckReason.END_BEFORE_START in EventValidator.validate(ev(end = "2026-12-25T10:00"), input).reasons)
    @Test fun tooLong() = assertTrue(CheckReason.TOO_LONG in EventValidator.validate(ev(end = "2027-01-25T10:00"), input).reasons)
    @Test fun deadlineAfterStart() = assertTrue(CheckReason.DEADLINE_AFTER_START in EventValidator.validate(ev(dl = "2026-12-30T10:00"), input).reasons)
    @Test fun deadlineOk() {
        val v = EventValidator.validate(ev(dl = "2026-12-20T23:59", dlSrc = "23g59 ngày 20/12"), input)
        assertTrue(v.reasons.toString(), v.reasons.isEmpty())
    }
    @Test fun locationNotInText() = assertTrue(CheckReason.LOCATION_NOT_IN_TEXT in EventValidator.validate(ev(loc = "Phòng 999"), input).reasons)
    @Test fun allDayNeedsCheck() = assertTrue(CheckReason.TIME_MISSING in EventValidator.validate(ev(start = "2026-12-25", src = "25/12/2026"), input).reasons)
    @Test fun ambiguity() = assertTrue(CheckReason.AMBIGUOUS in EventValidator.validate(ev(amb = listOf(Ambiguity.YEAR_INFERRED)), input).reasons)
    @Test fun noDate() = assertTrue(CheckReason.NO_DATE in EventValidator.validate(ev(start = null, src = null), input).reasons)
    @Test fun outOfRangeLinkIgnored() = assertNull(EventValidator.validate(ev(link = 9), input).fields.regUrl)
    @Test fun nonHttpLinkIgnored() = assertNull(EventValidator.validate(ev(link = 2), input).fields.regUrl)
    @Test fun emptyTitle() = assertTrue(CheckReason.BAD_TITLE in EventValidator.validate(ev(title = "  "), input).reasons)
    @Test fun injectedUrlInTitleIsJustText() {
        val v = EventValidator.validate(ev(title = "Click https://evil.example now"), input)
        assertNull(v.fields.regUrl?.takeIf { "evil" in it })
    }
}

class EventMatcherTest {
    private fun k(id: Long, ord: Int, t: String, h: String) = EventMatcher.Known(id, ord, t, h)
    private fun f(ord: Int, t: String, h: String) = EventMatcher.Fresh(ord, t, h)

    @Test fun unchanged() = assertEquals(
        listOf(EventMatcher.Outcome.Unchanged(0, 1)), EventMatcher.reconcile(listOf(k(1, 0, "Hội thảo AI", "h")), listOf(f(0, "Hội thảo AI", "h"))))
    @Test fun changedTime() = assertEquals(
        listOf(EventMatcher.Outcome.Changed(0, 1)), EventMatcher.reconcile(listOf(k(1, 0, "Hội thảo AI", "h1")), listOf(f(0, "Hội thảo AI", "h2"))))
    @Test fun removedEvent() {
        val out = EventMatcher.reconcile(
            listOf(k(1, 0, "Hội thảo AI", "a"), k(2, 1, "Cuộc thi lập trình", "b")),
            listOf(f(0, "Hội thảo AI", "a")))
        assertTrue(EventMatcher.Outcome.Removed(2) in out)
    }
    @Test fun addedEvent() {
        val out = EventMatcher.reconcile(listOf(k(1, 0, "Hội thảo AI", "a")), listOf(f(0, "Hội thảo AI", "a"), f(1, "Ngày hội việc làm", "c")))
        assertTrue(EventMatcher.Outcome.Added(1) in out)
    }
    @Test fun reorderedMatchesByTitle() {
        val out = EventMatcher.reconcile(
            listOf(k(1, 0, "Hội thảo AI", "a"), k(2, 1, "Cuộc thi lập trình", "b")),
            listOf(f(0, "Cuộc thi lập trình", "b"), f(1, "Hội thảo AI", "a")))
        assertEquals(setOf(EventMatcher.Outcome.Unchanged(0, 2), EventMatcher.Outcome.Unchanged(1, 1)), out.toSet())
    }
    @Test fun crossSourceDuplicate() {
        val d = LocalDate.of(2026, 12, 25)
        assertTrue(EventMatcher.isDuplicate(d, "Hội thảo Trí tuệ nhân tạo 2026", d, "HỘI THẢO TRÍ TUỆ NHÂN TẠO 2026"))
        assertFalse(EventMatcher.isDuplicate(d, "Hội thảo AI", d.plusDays(1), "Hội thảo AI"))
        assertFalse(EventMatcher.isDuplicate(d, "Hội thảo AI", d, "Cuộc thi lập trình"))
    }
    @Test fun fieldsHashStableAndSensitive() {
        val a = EventFields("Hội thảo", LocalDateTime.of(2026, 12, 25, 14, 0), null, false, "A", null, null)
        assertEquals(EventMatcher.fieldsHash(a), EventMatcher.fieldsHash(a.copy(title = "HỘI THẢO")))
        assertNotEquals(EventMatcher.fieldsHash(a), EventMatcher.fieldsHash(a.copy(location = "B")))
        assertEquals(setOf("location"), EventMatcher.diff(a, a.copy(location = "B")).keys)
    }
}
