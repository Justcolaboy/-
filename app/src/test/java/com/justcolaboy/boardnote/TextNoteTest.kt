package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.*
import com.justcolaboy.boardnote.data.model.ContentBlock
import com.justcolaboy.boardnote.data.model.ImageInfo
import com.justcolaboy.boardnote.data.model.ResultDocument
import com.justcolaboy.boardnote.data.model.TextLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TextNoteTest {
    @Test
    fun deduplicationNormalizesPunctuationAndEquivalentPhrases() {
        assertEquals(
            knowledgePointKey("保持温度不变时，压强与体积呈反比。"),
            knowledgePointKey("保持温度不变时, 压强与体积成反比！")
        )
        assertEquals(
            knowledgePointKey("比较曲线时，采样间隔须保持恒定。"),
            knowledgePointKey("比较曲线时，采样间隔须维持不变。")
        )
        assertEquals(knowledgePointKey("实验要求每次测量后，记录读数并计算误差。"),
            knowledgePointKey("实验要求每次测量后记录读数并计算误差 。"))
        assertEquals(knowledgePointKey("本组分析指出，实验要求每次测量后，记录读数并计算误差。"),
            knowledgePointKey("本组分析指出，实验要求每次测量后记录读数并计算误差。"))
        assertEquals(knowledgePointKey("当质量不变时，加速度随合外力增大而增大。"),
            knowledgePointKey("质量不变时，加速度随合外力增大而增大。"))
    }

    @Test
    fun deduplicationKeepsDifferentConditionsQuantitiesAndOperators() {
        val variants = listOf(
            "保持温度不变时，压强与体积成反比。" to "保持体积不变时，压强与温度成正比。",
            "施加电压为 1.5 V。" to "施加电压为 15 V。",
            "脉冲持续 5 ms。" to "脉冲持续 5 s。",
            "输出满足 I=-U/R。" to "输出满足 I=U/R。",
            "排列数为 n!。" to "排列数为 n。",
            "排列数为 n!" to "排列数为 n。",
            "函数取值为 f(x,y)。" to "函数取值为 f(xy)。",
            "仅在电阻大于 10 Ω 时接通。" to "仅在电阻不大于 10 Ω 时接通。",
            "电阻应小于 10 Ω。" to "电阻应大于 10 Ω。"
        )
        for ((first, second) in variants) {
            assertFalse(knowledgePointKey(first) == knowledgePointKey(second))
        }
    }

    @Test
    fun deduplicationKeepsDifferentControlExperimentsAndTheFirstValidDuplicate() {
        val original = rawNote()
        val raw = original.copy(body = original.body + listOf(
            TextNoteBlock(ContentBlock("mass-fixed", "text", 5), "保持小车质量不变时，加速度与合外力呈正相关。"),
            TextNoteBlock(ContentBlock("force-fixed", "text", 6), "保持小车合外力不变时，加速度与质量呈负相关。")
        ))
        val first = CloudClaim("加速度与合外力呈正相关关系，前提是保持小车质量不变。",
            listOf(CloudEvidence(raw.body.size - 1, raw.body[raw.body.lastIndex - 1].text)))
        val second = CloudClaim("加速度与质量呈负相关关系，前提是保持小车合外力不变。",
            listOf(CloudEvidence(raw.body.size, raw.body.last().text)))
        val duplicate = first.copy(text = first.text.replace("呈正相关关系，", "呈正相关, "))
        val result = applyCloudResult(raw, CloudNoteResult(grounded().copy(points = listOf(first, second, duplicate))))
        assertEquals(listOf(first.text, second.text), result.keyPoints.map { it.text })
        assertEquals(listOf("mass-fixed", "force-fixed"), result.keyPoints.map { it.blockId })
    }

    @Test
    fun exportsCorrectedTextInReadingOrderWithPendingStatus() {
        val corrected = ContentBlock("first", "title", 0, text = "机器标题", lines = listOf(
            TextLine("t1", machineText = "机器标题", humanText = "人工修订 [标题]")
        ))
        val pending = ContentBlock("second", "text", 1, status = "needs_review", text = "还需核对的第二行")
        val note = textNoteFor(document(pending, corrected))
        assertNull(note.summary)
        val plain = note.toFileText(markdown = false)
        assertFalse(plain.contains("机器标题"))
        assertTrue(plain.indexOf("人工修订 [标题]") in 0 until plain.indexOf("还需核对的第二行"))
        assertTrue(plain.contains("【待核对】还需核对的第二行"))
        val markdown = note.toFileText(markdown = true)
        assertTrue(markdown.contains("### 人工修订 \\[标题\\]"))
    }

    @Test
    fun rejectsWrongNoteEvidenceAndUnrelatedClaims() {
        val raw = rawNote()
        val wrongQuote = CloudOutline(
            CloudClaim("整理功能在生成后会立刻保存。", listOf(CloudEvidence(1, "显示摘要和知识点"))),
            listOf(grounded().points.first())
        )
        assertThrows(IllegalArgumentException::class.java) { applyCloudResult(raw, CloudNoteResult(wrongQuote)) }
        val unrelated = CloudClaim("录入后可以在软件里停止校对。", grounded().summary.evidence)
        assertThrows(IllegalArgumentException::class.java) {
            applyCloudResult(raw, CloudNoteResult(grounded().copy(summary = unrelated)))
        }
        val wrongId = grounded().summary.copy(evidence = listOf(CloudEvidence(80, "植物借助叶绿素")))
        assertThrows(IllegalArgumentException::class.java) {
            applyCloudResult(raw, CloudNoteResult(grounded().copy(summary = wrongId)))
        }
    }

    @Test
    fun missingQuoteDoesNotDiscardOtherEvidenceAndOcrRepairIsNarrow() {
        val valid = grounded()
        val summary = valid.summary.copy(evidence = valid.summary.evidence + CloudEvidence(2))
        val result = applyCloudResult(rawNote(), CloudNoteResult(valid.copy(summary = summary)))
        assertEquals(valid.summary.text, result.summary?.text)
        val encoding = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val oldPlusShape = encoding.decodeFromString(CloudEvidence.serializer(), """{"ref":2,"text":"只有原文"}""")
        assertEquals(CloudEvidence(2), oldPlusShape)
        val fact = "弹簧劲度系数不变，增加振子质量后周期增大。"
        val original = fact + "板书角落有残缺字符『周朞 T=? 2π√ m/…』。"
        assertEquals(fact, repairOcrCitation(original, original.replace('朞', '朇')))
        assertEquals(fact, repairOcrCitation(original, original.replace('朞', '朥')))
        val ble = "扫描设备无需建立连接即可收到低功耗蓝牙广播。"
        val noisyBle = ble + "乱码（蓝玡）。"
        assertEquals(ble, repairOcrCitation(noisyBle, noisyBle.replace('玡', '牙')))
        assertEquals(null, repairOcrCitation("弹簧劲度系数不变，增加质量后周期增大。",
            "弹簧劲度系数不变，增加质量后周期减大。"))
        assertEquals(null, repairOcrCitation(original + original, original.replace('朞', '朇')))
    }

    @Test
    fun summaryPreviewDoesNotServeAsFinalResult() {
        val preview = """{"event":"summary","text":"这是一段完整的摘要预览。"}""" + "\n"
        val seen = mutableListOf<String>()
        assertThrows(AiError::class.java) {
            readOrganizationStream(preview.byteInputStream(), false, seen::add)
        }
        assertEquals(listOf("这是一段完整的摘要预览。"), seen)
        val final = """{"event":"result","result":{"points":[]}}""" + "\n"
        assertEquals("""{"points":[]}""", readOrganizationStream((preview + final).byteInputStream(), false) {})
    }

    @Test
    fun retainsGroundedCompletePointsAndBindsTheirOrigin() {
        val raw = rawNote()
        val valid = grounded()
        val truncated = CloudClaim("植物借助叶绿素获取光能，从而。", valid.summary.evidence)
        val copied = CloudClaim("植物借助叶绿素吸收光能。", valid.summary.evidence)
        val note = applyCloudResult(raw, CloudNoteResult(valid.copy(points = valid.points + truncated + copied)))
        assertEquals(valid.summary.text, note.summary?.text)
        assertEquals("a", note.summary?.blockId)
        assertEquals(listOf(valid.points.first().text), note.keyPoints.map { it.text })
        assertEquals("b", note.keyPoints.single().blockId)
    }

    @Test
    fun exactSecondaryEvidenceCanSupplyContextWithoutMatchingTheParaphrase() {
        val valid = grounded()
        val point = valid.points.single()
        val context = CloudEvidence(3, "实验需要记记录观测结果")
        val qualified = point.copy(evidence = listOf(context) + point.evidence)
        val result = applyCloudResult(rawNote(), CloudNoteResult(valid.copy(points = listOf(qualified))))
        assertEquals("b", result.keyPoints.single().blockId)

        for (evidence in listOf(listOf(context), qualified.evidence + CloudEvidence(3, "这个引文不在第三条"))) {
            assertThrows(IllegalArgumentException::class.java) {
                applyCloudResult(rawNote(), CloudNoteResult(valid.copy(points = listOf(point.copy(evidence = evidence)))))
            }
        }
    }

    @Test
    fun crossNoteEvidenceBindsToItsOwnerAndWebLinksExportWithTheirTitles() {
        val regular = grounded()
        val reference = CourseSource(CloudCourseBlock(301, 1, "温度控制是对照实验的必要步骤。"),
            "previous-note", "a", "实验前一课", false)
        val combined = CloudClaim("观察植物生长的对照实验应进行温度控制。", listOf(
            CloudEvidence(301, "温度控制是对照实验"), CloudEvidence(2, "观察植物生长")
        ))
        val supplements = listOf(
            WebSupplement("公开课补充说明。", listOf(WebSource("植物实验课", "https://example.edu/biology"))),
            WebSupplement("缺少有效出处。", listOf(WebSource("无效", "javascript:alert(1)")))
        )
        val outline = regular.copy(points = listOf(combined) + regular.points)
        val result = CloudNoteResult(outline, course = listOf(reference), supplements = supplements)
        val note = applyCloudResult(rawNote(), result)
        val evidence = note.keyPoints.first().citations.first()
        assertEquals("previous-note", evidence.noteId)
        assertEquals("a", evidence.blockId)
        assertTrue(note.related)
        assertEquals(supplements.first(), note.supplements.single())
        assertTrue(note.toFileText(true).contains("[植物实验课](<https://example.edu/biology>)"))
        assertTrue(note.toFileText(false).contains("《实验前一课》"))
        assertEquals(regular.points.first().text, applyCloudResult(rawNote(), result.copy(course = emptyList())).keyPoints.single().text)
    }

    @Test
    fun repairsOnlyEligibleUnconfirmedBlocksAndPreservesNumbers() {
        val raw = rawNote()
        val update = CloudProofread(listOf(
            CloudCorrection(1, "植物利用叶绿素吸收光能。"),
            CloudCorrection(2, "实验在温度为30度的条件下记录植物生长。"),
            CloudCorrection(3, "实验需要记录观测结果。"),
            CloudCorrection(4, "人为替换一段文字。")
        ))
        assertEquals(listOf(2, 3), raw.proofreadBlocks().map { it.ref })
        val note = applyCloudResult(raw, CloudNoteResult(grounded(), update))
        assertEquals(raw.body[0], note.body[0])
        assertEquals(raw.body[1], note.body[1])
        assertEquals("实验需要记录观测结果。", note.body[2].text)
        assertEquals(raw.body[3], note.body[3])
        assertTrue(note.toFileText(true).contains("AI 修订"))
    }

    @Test
    fun cloudServiceRequiresHttpsExceptExplicitDebugLoopback() {
        val token = "fixture-client-token"
        assertEquals("https://gateway.example/api/notes/organize", CloudAiSettings("https://gateway.example/", token)
            .validEndpoint(false).toString())
        assertThrows(AiError::class.java) { CloudAiSettings("http://gateway.example", token).validEndpoint(true) }
        assertThrows(AiError::class.java) { CloudAiSettings("http://127.0.0.1:8765", token).validEndpoint(false) }
        assertThrows(AiError::class.java) { CloudAiSettings("https://gateway.example/?redirect=1", token).validEndpoint(false) }
        assertEquals("127.0.0.1", CloudAiSettings("http://127.0.0.1:8765", token).validEndpoint(true).host)
    }

    @Test
    fun verifiesExactQuotesAcrossAdjacentOcrBlocksAndUsesTheirStartingBlock() {
        val raw = textNoteFor(document(
            ContentBlock("line-1", "text", 0, text = "进行对照实验时，两个小组都应控制"),
            ContentBlock("line-2", "text", 1, text = "温度和光照强度，记录植物生长情况。"),
            ContentBlock("line-3", "text", 2, text = "每隔两天记录一次叶片数量。")
        ))
        val quote = "两个小组都应控制温度和光照强度"
        val claim = CloudClaim(
            "对照实验的两个小组需要保持温度和光照条件一致。",
            listOf(CloudEvidence(1, quote))
        )
        val point = CloudClaim(
            "以叶片数量为观测指标，每两天记录一次。",
            listOf(CloudEvidence(3, "每隔两天记录一次叶片数量"))
        )
        val note = applyCloudResult(raw, CloudNoteResult(CloudOutline(claim, listOf(point))))
        assertEquals("line-1", note.summary?.blockId)
        assertEquals("line-3", note.keyPoints.single().blockId)

        for (evidence in listOf(CloudEvidence(1, "温度和光照强度"), CloudEvidence(1, "两个小组都应改变温度和光照强度"))) {
            val invalid = claim.copy(evidence = listOf(evidence))
            assertThrows(IllegalArgumentException::class.java) {
                applyCloudResult(raw, CloudNoteResult(CloudOutline(invalid, listOf(point))))
            }
        }
    }

    @Test
    fun reconnectsWordsButKeepsColumnsHeadingsAndParagraphGaps() {
        fun line(order: Int, x: Float, y: Float, text: String, type: String = "text", status: String = "auto") =
            ContentBlock("b$order", type, order, text = text, status = status,
                polygon = listOf(listOf(x, y), listOf(x + 200, y), listOf(x + 200, y + 20), listOf(x, y + 20)))
        val note = textNoteFor(document(
            line(0, 0f, 0f, "课程学习", "title"),
            line(1, 0f, 30f, "保持信仰坚"),
            line(2, 0f, 58f, "定，努力成为时代新人", status = "needs_review"),
            line(3, 18f, 130f, "这里是下一段"),
            line(4, 300f, 0f, "energy"),
            line(5, 300f, 28f, "balance"),
            line(6, 300f, 56f, "二、后续内容"),
            line(7, 300f, 85f, "原图", "diagram")
        ))
        val paragraphs = note.paragraphs()
        assertEquals(listOf("课程学习", "保持信仰坚定，努力成为时代新人", "这里是下一段", "energy balance", "二、后续内容", "原图"),
            paragraphs.map { it.fragments.joinToString("") })
        assertEquals(listOf("b1", "b2"), paragraphs[1].blocks.map { it.source.id })
        for (markdown in listOf(false, true)) {
            assertTrue(note.toFileText(markdown).contains("【待核对】保持信仰坚定，努力成为时代新人\n\n"))
        }
    }

    @Test
    fun avoidsDuplicatingContinuationWhenApplyingExistingCloudRepairs() {
        val raw = rawNote().let { it.copy(body = it.body + textNoteFor(document(
            ContentBlock("e", "text", 4, text = "每次记录都应始"),
            ContentBlock("f", "text", 5, text = "终保留原始的纸质记录。"),
            ContentBlock("g", "text", 6, status = "needs_review", text = "后续操做时，请保"),
            ContentBlock("h", "text", 7, text = "留本次所有的观察结果。")
        )).body) }
        val updates = CloudProofread(listOf(
            CloudCorrection(6, "始终保留原始的纸质记录。"),
            CloudCorrection(7, "后续操作时，请保")
        ))
        val note = applyCloudResult(raw, CloudNoteResult(grounded(), updates))
        assertEquals(raw.body[5], note.body[5])
        assertTrue(note.body[6].repaired)
        val export = note.toFileText(false)
        assertTrue(export.contains("每次记录都应始终保留原始的纸质记录。"))
        assertTrue(export.contains("【AI 修订，待核对】后续操作时，请保留本次所有的观察结果。"))
        assertFalse(export.contains("始始终"))
    }

    @Test
    fun separatesAnInlineSectionHeadingWithoutBreakingThePrecedingWord() {
        val note = textNoteFor(document(
            ContentBlock("a", "text", 0, text = "下一个工作是复"),
            ContentBlock("b", "text", 1, text = "习。二、汇总完整的实验观察记录"),
            ContentBlock("c", "text", 2, text = "首先整理记录表，再制作图表。")
        ))
        val paragraphs = note.paragraphs()
        assertEquals(listOf("下一个工作是复习。", "二、汇总完整的实验观察记录", "首先整理记录表，再制作图表。"),
            paragraphs.map { it.fragments.joinToString("") })
        assertEquals(listOf("a", "b"), paragraphs.first().blocks.map { it.source.id })
        assertEquals("b", paragraphs[1].blocks.single().source.id)
    }

    @Test
    fun readingJoinsPhysicalRowsAndKeepsDiagramLabelsAndColumnsSeparate() {
        fun box(order: Int, text: String, l: Float, t: Float, r: Float, b: Float, type: String = "text") =
            ContentBlock("b$order", type, order, text = text,
                polygon = listOf(listOf(l, t), listOf(r, t), listOf(r, b), listOf(l, b)))
        val note = textNoteFor(document(
            box(6, "(2) BLE涨GAP角色和GATT角色", 250f, 700f, 1424f, 816f),
            box(7, "GAPCentral（中心设备）", 330f, 824f, 1120f, 952f),
            box(8, "扫描设备，主动发起连接ATClien部访肠务等", 1222f, 826f, 2860f, 990f),
            box(9, "GAPeripheral(外围设备）广播、接受连接", 308f, 956f, 1750f, 1096f),
            box(10, "征值", 2758f, 982f, 2880f, 1076f),
            box(11, "GATT Sever 提供服务及特征值", 1898f, 986f, 2756f, 1118f),
            box(12, "手机", 404f, 1084f, 610f, 1228f),
            box(13, "RK3288", 1056f, 1092f, 1332f, 1220f),
            box(14, "播", 718f, 1140f, 1018f, 1332f)
        ))
        val paragraphs = note.paragraphs()
        assertEquals(listOf("b6", "b7", "b8"), paragraphs[0].blocks.map { it.source.id })
        assertEquals(listOf("b10"), paragraphs[2].blocks.map { it.source.id })
        assertEquals(listOf("b11"), paragraphs[3].blocks.map { it.source.id })
        assertEquals(listOf("b12", "b13", "b14"), paragraphs.drop(4).flattenBlocks().map { it.source.id })
        assertEquals((6..14).map { "b$it" }, note.body.map { it.source.id })
        assertFalse(note.toFileText(false).contains("特征值征值"))
        assertTrue(note.toFileText(false).contains("征值"))

        val legitimate = textNoteFor(document(
            box(10, "征值", 2758f, 982f, 2880f, 1076f),
            box(11, "GATT Sever 提供服务及特", 1898f, 986f, 2756f, 1118f)
        )).paragraphs().single()
        assertEquals(listOf("b11", "b10"), legitimate.blocks.map { it.source.id })
        assertEquals("GATT Sever 提供服务及特征值", legitimate.fragments.joinToString(""))
    }

    @Test
    fun readingJoinsSentencesAndSplitWordsOnlyWithinTheSameColumn() {
        fun box(order: Int, text: String, x: Float, y: Float, width: Float = 180f) =
            ContentBlock("b$order", "text", order, text = text,
                polygon = listOf(listOf(x, y), listOf(x + width, y), listOf(x + width, y + 20), listOf(x, y + 20)))
        val note = textNoteFor(document(
            box(0, "低功耗蓝牙用于短距离通信。", 0f, 0f),
            box(1, "设备可以主动发起连", 0f, 28f),
            box(2, "接并交换数据。", 0f, 56f, 100f),
            box(3, "另一个栏目的内容。", 300f, 56f),
            box(4, "独立标题", 300f, 120f)
        ))
        assertEquals(listOf("低功耗蓝牙用于短距离通信。设备可以主动发起连接并交换数据。",
            "另一个栏目的内容。", "独立标题"), note.paragraphs().map { it.fragments.joinToString("") })
    }

    private fun List<NoteParagraph>.flattenBlocks() = flatMap { it.blocks }

    @Test
    fun readingPreservesConfirmedMultilineTextAndSourceOrder() {
        val right = ContentBlock("right", "text", 0, status = "confirmed", text = "人工第一行\n人工第二行",
            polygon = listOf(listOf(200f, 0f), listOf(300f, 0f), listOf(300f, 20f), listOf(200f, 20f)))
        val left = ContentBlock("left", "text", 1, status = "confirmed", text = "左侧人工内容",
            polygon = listOf(listOf(100f, 0f), listOf(195f, 0f), listOf(195f, 20f), listOf(100f, 20f)))
        val paragraphs = textNoteFor(document(right, left)).paragraphs()
        assertEquals(listOf("right", "left"), paragraphs.flatMap { it.blocks }.map { it.source.id })
        assertEquals("人工第一行\n人工第二行", paragraphs.first().fragments.first())
    }

    @Test
    fun manualBlockOrderIsPreservedInReadingLayout() {
        val right = ContentBlock("right", "text", 0, text = "右侧较长的文字内容",
            polygon = listOf(listOf(200f, 0f), listOf(300f, 0f), listOf(300f, 20f), listOf(200f, 20f)))
        val left = ContentBlock("left", "text", 1, text = "左侧较长的文字内容",
            polygon = listOf(listOf(100f, 0f), listOf(195f, 0f), listOf(195f, 20f), listOf(100f, 20f)))
        val document = NoteBlockLayout(order = listOf("right", "left")).apply(document(right, left))
        val note = textNoteFor(document)
        assertTrue(note.manualOrder)
        assertEquals(listOf("right", "left"), note.paragraphs().flatMap { it.blocks }.map { it.source.id })
    }

    private fun rawNote() = textNoteFor(document(
        ContentBlock("a", "text", 0, status = "confirmed", text = "植物借助叶绿素吸收光能。"),
        ContentBlock("b", "text", 1, text = "实验在温度为20度的条件下观察植物生长。"),
        ContentBlock("c", "text", 2, text = "实验需要记记录观测结果。"),
        ContentBlock("d", "text", 3, text = "机器正文", lines = listOf(
            TextLine("rev", machineText = "机器正文", humanText = "保留人工修改过的正文。")
        ))
    ))

    private fun grounded() = CloudOutline(
        CloudClaim("叶绿素吸收光能是植物利用光线的一个环节。", listOf(CloudEvidence(1, "叶绿素吸收光能"))),
        listOf(CloudClaim("观察植物生长时，实验的温度条件设在20度。", listOf(CloudEvidence(2, "温度为20度的条件下观察植物生长"))))
    )

    private fun document(vararg blocks: ContentBlock) = ResultDocument(
        "0.1", "fixture", "fixture-1", ImageInfo("input.jpg", 160, 120), blocks = blocks.toList()
    )
}
