package io.github.ngth1010v.campusradar.ingest

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Test

class ListingLinkExtractorTest {
    @Test
    fun headingTextBeatsLongerReadMoreLink() {
        // Drupal teaser markup as on student.uit.edu.vn: heading link plus "Xem thêm về <title>".
        val item = { slug: String, title: String ->
            """<article><h2><a href="/$slug">$title</a></h2><p>Nội dung</p>
               <a href="/$slug">Xem thêm<span class="element-invisible"> về $title</span></a></article>"""
        }
        val html = "<html><body><main>" +
            item("thong-bao-a", "Thông báo lịch thi học kỳ 1") +
            item("thong-bao-b", "Thông báo đăng ký học phần") +
            item("thong-bao-c", "Thông báo nghỉ lễ Tết Dương lịch") +
            "</main></body></html>"
        val links = ListingLinkExtractor.extract(Jsoup.parse(html, "https://student.uit.edu.vn/thong-bao-chung"), "https://student.uit.edu.vn/thong-bao-chung")
        assertEquals(
            listOf("Thông báo lịch thi học kỳ 1", "Thông báo đăng ký học phần", "Thông báo nghỉ lễ Tết Dương lịch"),
            links.map { it.text },
        )
    }
}
