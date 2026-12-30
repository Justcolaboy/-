package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class NoteStudyTest {
    @Test fun examQuerySendsOnlyExplicitTopicAndOptionalYear() {
        assertEquals("大学物理 2024", examQuery(" 大学物理 ", "2024"))
        assertEquals("大学物理", examQuery("大学物理", ""))
        assertThrows(IllegalArgumentException::class.java) { examQuery("笔记\n正文", "") }
        assertThrows(IllegalArgumentException::class.java) { examQuery("考试", "24") }
        assertThrows(IllegalArgumentException::class.java) { examQuery("字".repeat(80), "2024") }
    }

    @Test fun wrongTopicsIncludeMistakesAndSelfAssessment() {
        val question = StudyQuestion("short", "题干", emptyList(), "答案", "解释", "力学", emptyList())
        val attempt = StudyAttempt("a", 1, question, "作答", null, sources = emptyList())
        val rows = listOf(attempt, attempt.copy(id = "b", assessment = "需复习"),
            attempt.copy(id = "c", correct = false), attempt.copy(id = "d", assessment = "已掌握"))
        assertEquals(listOf("力学" to 2), weakStudyTopics(rows))
        val serialized = Json.encodeToString(StudyAttempt.serializer(), rows[1])
        assertEquals(rows[1], Json.decodeFromString(StudyAttempt.serializer(), serialized))
    }

    @Test fun referencesBindToExactNoteAndBlockAndRejectInventedText() {
        val first = StudyAnchor("physics", "same-block", "合外力与加速度同向。")
        val second = StudyAnchor("math", "same-block", "连续与可导是两个条件。")
        val input = createStudyInput(listOf(first, second))
        assertEquals(second, input.citations(listOf(CloudEvidence(2, "连续与可导"))).single().anchor)
        assertTrue(input.citations(listOf(CloudEvidence(1, "连续与可导"))).isEmpty())
        assertTrue(input.citations(listOf(CloudEvidence(2))).isEmpty())
        assertTrue(input.citations(listOf(CloudEvidence(3, "连续与可导"))).isEmpty())
    }

    @Test fun boundedInputDoesNotIncludeUnsentAnchors() {
        val input = createStudyInput(List(301) { StudyAnchor("note", "b$it", "内容") })
        assertEquals(300, input.blocks.size)
        assertTrue(input.omitted)
        assertFalse(input.anchors.containsKey(301))
        val large = createStudyInput(List(3) { StudyAnchor("note", "l$it", "字".repeat(9_000)) })
        assertEquals(2, large.blocks.size)
        assertTrue(large.omitted)
    }

    @Test fun questionsRequireVerifiedEvidenceAndValidateTypeAndScoring() {
        val input = createStudyInput(listOf(StudyAnchor("n", "b", "存在两个正确条件。")))
        val choice = StudyQuestion("multiple", "选出正确条件", listOf("一", "二", "三", "四"),
            "AC", "解析", "条件", listOf(CloudEvidence(1, "两个正确条件")))
        assertTrue(choice.validFor("multiple", input))
        assertEquals(true, choice.correct("CA"))
        assertEquals(false, choice.correct("A"))
        assertFalse(choice.copy(answer = "AA").validFor("multiple", input))
        assertFalse(choice.copy(answer = "CA").validFor("multiple", input))
        assertFalse(choice.copy(answer = "AE").validFor("multiple", input))
        assertFalse(choice.copy(topic = "").validFor("multiple", input))
        assertFalse(StudyQuiz(listOf(choice, choice.copy(stem = choice.stem + " "))).validFor("multiple", 2, input))
        assertFalse(choice.copy(evidence = listOf(CloudEvidence(1, "没有来源"))).validFor("multiple", input))
        val short = choice.copy(type = "short", choices = emptyList(), answer = "写出两个条件。")
        assertTrue(short.validFor("short", input))
        assertNull(short.correct("个人回答"))
        assertTrue(choice.copy(type = "boolean", choices = listOf("正确", "错误"), answer = "A").validFor("boolean", input))
        assertFalse(choice.copy(type = "boolean", choices = emptyList(), answer = "A").validFor("boolean", input))
    }

    @Test fun oldRequestOmitsOptionsAndStudyRequestUsesContractKeys() {
        val json = Json
        assertFalse(json.encodeToString(CloudRequest.serializer(), CloudRequest("outline", emptyList())).contains("options"))
        val request = CloudRequest("quiz", listOf(CloudBlock(1, "文字")), options = mapOf("type" to "single"))
        assertTrue(json.encodeToString(CloudRequest.serializer(), request).contains("\"options\":{\"type\":\"single\"}"))
    }
}
