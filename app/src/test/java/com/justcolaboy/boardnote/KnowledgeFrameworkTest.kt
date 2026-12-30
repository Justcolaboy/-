package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.*
import org.junit.Assert.*
import org.junit.Test

class KnowledgeFrameworkTest {
    private val page = FrameworkMaterial(FrameworkSource("pdf", "", 2), "第二页", "动量等于质量乘速度。")
    private val note = FrameworkMaterial(FrameworkSource("note", "a"), "板书", "合外力与加速度同向。")
    private val root = FrameworkNode(1, 0, "根", "解释", listOf(CloudEvidence(1, "动量等于质量")))
    private val child = FrameworkNode(2, 1, "子项", "说明", listOf(CloudEvidence(2, "合外力与加速度同向")))

    @Test fun matchesStableSourcesAcrossRefRenumberingAndKeepsPersonalChanges() {
        val initial = buildFramework(FrameworkResponse(listOf(root, child)), listOf(page, note), null)
        val edited = initial.copy(nodes = initial.nodes.map {
            if (it.id == 1) it.copy(customTitle = "我的动量", customText = "我的说明", mastered = true) else it
        })
        val next = buildFramework(FrameworkResponse(listOf(root.copy(evidence = listOf(CloudEvidence(2, "动量等于质量"))),
            child.copy(evidence = listOf(CloudEvidence(1, "合外力与加速度同向"))))), listOf(note, page), edited)
        assertEquals("我的动量", next.nodes.first().customTitle)
        assertTrue(next.nodes.first().mastered)
        assertEquals(2, next.nodes.first().citations.single().source.page)
        assertNotEquals(initial.fingerprint, next.fingerprint)
        assertNotEquals(initial.fingerprint, frameworkFingerprint(listOf(page.copy(text = "已更新"), note)))
    }

    @Test fun rejectsInvalidParentsAndQuotesAndDoesNotTransferAmbiguousEdits() {
        assertThrows(IllegalArgumentException::class.java) {
            buildFramework(FrameworkResponse(listOf(root.copy(parent = 1))), listOf(page), null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            buildFramework(FrameworkResponse(listOf(root.copy(evidence = listOf(CloudEvidence(1, "伪造出处"))))), listOf(page), null)
        }
        val initial = buildFramework(FrameworkResponse(listOf(root)), listOf(page), null)
        val edited = initial.copy(nodes = initial.nodes.map { it.copy(mastered = true) })
        val split = buildFramework(FrameworkResponse(listOf(root, root.copy(id = 2, title = "不同概念"))), listOf(page), edited)
        assertTrue(split.nodes.none { it.mastered })
    }
}
