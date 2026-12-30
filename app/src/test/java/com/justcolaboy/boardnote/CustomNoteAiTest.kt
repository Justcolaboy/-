package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.AiError
import com.justcolaboy.boardnote.data.CustomAiSettings
import com.justcolaboy.boardnote.data.WebSupplements
import com.justcolaboy.boardnote.data.parseCustomWeb
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.Assert.*
import org.junit.Test

class CustomNoteAiTest {
    private val settings = CustomAiSettings("https://example.org/v1",
        "fixture-api-key", "example-model")

    @Test fun acceptsstructuredWorkspaceAndNormalizesAFullEndpoint() {
        val full = settings.copy(baseUrl = settings.baseUrl + "/responses")
        assertEquals(settings.baseUrl + "/chat/completions", full.endpoint().toString())
        assertFalse(full.supportsWeb())
        assertThrows(AiError::class.java) { settings.copy(baseUrl = "http://example.org/v1").endpoint() }
        assertThrows(AiError::class.java) { settings.copy(baseUrl = "https://user@example.org/v1").endpoint() }
    }

    @Test fun searchRetainsOnlyCitationsWithProviderSourceMetadata() {
        val raw = Json.parseToJsonElement("""
            {"output":{"search_info":{"search_results":[
                {"index":1,"title":"课程讲义","url":"https://example.org/lecture"},
                {"index":2,"title":"无效地址","url":"http://example.org/unverified"}
            ]},"choices":[{"finish_reason":"stop","message":{"content":[
                {"text":"应用定理前应逐项核对适用条件。[ref_1]\n这个知识点未找到可用原始出处。[ref_2]\n这条引用没有搜索结果佐证。[ref_3]"}
            ]}}]}}
        """.trimIndent())
        val result = Json.decodeFromJsonElement<WebSupplements>(parseCustomWeb(raw))
        val supplement = result.supplements.single()
        assertEquals("应用定理前应逐项核对适用条件。", supplement.text)
        assertEquals("https://example.org/lecture", supplement.sources.single().url)
    }

    @Test fun anUnsupportedCitationDoesNotDiscardOtherSentencesOnTheSameLine() {
        val raw = Json.parseToJsonElement("""
            {"output":{"search_info":{"search_results":[
                {"index":1,"title":"适用条件","url":"https://example.org/conditions"},
                {"index":3,"title":"定理应用","url":"https://example.org/applications"}
            ]},"choices":[{"finish_reason":"stop","message":{"content":[
                {"text":"函数需在闭区间上连续[ref_1]。这一条没有服务返回的出处[ref_8]。该定理可用来证明某些不等式。[ref_3]"}
            ]}}]}}
        """.trimIndent())
        val result = Json.decodeFromJsonElement<WebSupplements>(parseCustomWeb(raw))
        assertEquals(listOf("函数需在闭区间上连续。", "该定理可用来证明某些不等式。"),
            result.supplements.map { it.text })
        assertEquals(listOf("https://example.org/conditions", "https://example.org/applications"),
            result.supplements.map { it.sources.single().url })
    }
}
