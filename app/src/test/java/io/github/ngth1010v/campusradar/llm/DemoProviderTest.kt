package io.github.ngth1010v.campusradar.llm

import io.github.ngth1010v.campusradar.domain.AnnouncementInput
import io.github.ngth1010v.campusradar.domain.ExtractionContract
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DemoProviderTest {
    @Test
    fun promptLinesAreNotIndentedAndDemoKeepsTitle() = runBlocking {
        val input = AnnouncementInput(
            url = "https://student.uit.edu.vn/a", title = "Hội thảo AI", publishedAt = LocalDate.of(2026, 12, 19),
            links = emptyList(), text = "Thời gian: 14h00 ngày 25/12/2026\nĐịa điểm: Hội trường A", fetchedOn = LocalDate.of(2026, 12, 19),
        )
        val user = PromptBuilder.user(input, input.text)
        assertTrue(user.lines().none { it.startsWith(" ") })
        val r = DemoLlmProvider().extract(ExtractionRequest(PromptBuilder.SYSTEM, user, ExtractionContract.SCHEMA)) as LlmResult.Ok
        assertTrue(r.json, r.json.contains("\"title\":\"Hội thảo AI\""))
        assertTrue(r.json, r.json.contains("2026-12-25T14:00"))
        assertEquals(true, r.json.contains("Hội trường A"))
    }
}
