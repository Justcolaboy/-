package com.justcolaboy.boardnote.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

@Serializable
internal data class CloudBlock(val ref: Int, val text: String)

@Serializable
internal data class CloudRequest(val kind: String, val blocks: List<CloudBlock>, val context: List<CloudCourseBlock> = emptyList(),
    val options: Map<String, String> = emptyMap())

@Serializable
internal data class CloudCourseBlock(val ref: Int, val note: Int, val text: String)

@Serializable
internal data class CourseSource(val input: CloudCourseBlock, val noteId: String, val blockId: String, val title: String,
    val needsReview: Boolean)

@Serializable
internal data class CloudEvidence(val ref: Int, val quote: String? = null)

@Serializable
internal data class CloudClaim(val text: String, val evidence: List<CloudEvidence>)

@Serializable
internal data class CloudOutline(val summary: CloudClaim, val points: List<CloudClaim>,
    @SerialName("search_topic") val searchTopic: String? = null)

@Serializable
internal data class CloudCorrection(val ref: Int, val text: String)

@Serializable
internal data class CloudProofread(val corrections: List<CloudCorrection>)

@Serializable
internal data class CloudNoteResult(
    val outline: CloudOutline, val proofread: CloudProofread? = null,
    val course: List<CourseSource> = emptyList(), val supplements: List<WebSupplement> = emptyList()
)

@Serializable
internal data class WebSource(val title: String, val url: String) {
    fun valid(): Boolean = runCatching {
        val uri = java.net.URI(url)
        uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null && title.isNotBlank()
    }.getOrDefault(false)
}

@Serializable
internal data class WebSupplement(val text: String, val sources: List<WebSource>)

@Serializable
internal data class WebSupplements(val supplements: List<WebSupplement>)

private fun String.terms() = filter(Char::isLetterOrDigit).lowercase()
private fun String.bigrams() = terms().windowed(2).toSet()
private fun String.withoutWhitespace() = filterNot(Char::isWhitespace)

internal fun TextNote.cloudBlocks(): List<CloudBlock> =
    body.mapIndexed { index, block -> CloudBlock(index + 1, block.text) }

internal fun TextNote.proofreadBlocks(): List<CloudBlock> = body.withIndex()
    .filter { (_, block) -> !block.locked && block.source.type == "text" && block.text.length in 8..450 }
    .sortedWith(compareByDescending<IndexedValue<TextNoteBlock>> { it.value.needsReview }.thenBy { it.value.source.confidence })
    .take(8)
    .map { (index, block) -> CloudBlock(index + 1, block.text) }

private val unfinished = Regex("(?:从而|实现从|开始从|例如|比如|以及|并且|融入|主要包括|，为|，对|，而其)[。！？!?.]")
private val closingQuotes = charArrayOf('”', '’', '」', '』', '）', ')', '"')

private fun quoteStartsInBlock(blocks: List<TextNoteBlock>, index: Int, quote: String): Boolean {
    val first = blocks[index].text.withoutWhitespace()
    val excerpt = quote.withoutWhitespace()
    if (excerpt in first) return true

    // OCR can split a sentence across several successive line boxes.
    val following = blocks.subList(index + 1, minOf(index + 4, blocks.size))
    val joined = first + following.joinToString("") { it.text.withoutWhitespace() }
    val start = joined.indexOf(excerpt)
    return start >= 0 && first.length - start >= minOf(3, first.length)
}

private fun groundedPoint(blocks: List<TextNoteBlock>, claim: CloudClaim, maxLength: Int,
    course: Map<Int, CourseSource> = emptyMap()): TextNotePoint? {
    val text = claim.text.trim()
    val ending = text.trimEnd(*closingQuotes).lastOrNull()
    if (text.length !in 8..maxLength || ending == null || ending !in "。！？!?." ||
        unfinished.containsMatchIn(text) || claim.evidence.size !in 1..4) return null
    val terms = text.terms()
    val grams = text.bigrams()
    val sources = claim.evidence.mapNotNull { evidence ->
        val supplied = evidence.quote?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val index = evidence.ref - 1
        val block = blocks.getOrNull(index)
        val adjacent = course[evidence.ref]
        val original = block?.text ?: adjacent?.input?.text ?: return null
        if (supplied.length !in 3..180) return null
        val exact = if (block != null) quoteStartsInBlock(blocks, index, supplied)
            else supplied.withoutWhitespace() in original.withoutWhitespace()
        val quote = if (exact) supplied else repairOcrCitation(original, supplied) ?: return null
        if (quote.terms().length < minOf(5, original.terms().length)) return null
        val quoteGrams = quote.bigrams()
        val shared = quoteGrams.intersect(grams).size
        val sufficient = shared >= minOf(2, quoteGrams.size).coerceAtLeast(1)
        val source = NoteCitation(block?.source?.id ?: requireNotNull(adjacent).blockId, quote,
            block?.needsReview ?: requireNotNull(adjacent).needsReview, adjacent?.noteId, adjacent?.title)
        source to if (sufficient) shared else 0
    }
    // Exact copying and a valid-looking ID are insufficient to publish a claim.
    if (terms.isEmpty() || blocks.any { terms in it.text.terms() } || course.values.any { terms in it.input.text.terms() }) return null
    if (sources.none { it.first.noteId == null }) return null
    val strongest = sources.maxBy { it.second }
    if (strongest.second == 0) return null
    return TextNotePoint(text, strongest.first.blockId, sources.any { it.first.needsReview },
        (listOf(strongest.first) + sources.map { it.first }).distinctBy { it.noteId to it.blockId })
}

internal fun repairOcrCitation(original: String, quote: String): String? {
    if (quote.length < 12 || quote.length > original.length) return null
    val noise = Regex("""(?:残缺字符|乱码|OCR噪声)\s*[：:]?\s*(?:『[^』]+』|「[^」]+」|（[^）]+）|\([^)]+\))""")
    var match: String? = null
    for (start in 0..original.length - quote.length) {
        val candidate = original.substring(start, start + quote.length)
        val differences = quote.indices.filter { quote[it] != candidate[it] }
        if (differences.size != 1) continue
        val i = differences.single()
        val marked = noise.find(candidate) ?: continue
        val opening = candidate.indexOfAny(charArrayOf('『', '「', '（', '('), marked.range.first)
        if (opening < 0 || i <= opening || i >= marked.range.last ||
            quote[i] !in '\u4e00'..'\u9fff' || candidate[i] !in '\u4e00'..'\u9fff') continue
        val facts = candidate.take(marked.range.first)
        val sentenceEnd = facts.indexOfLast { it in "。！？" }
        if (sentenceEnd < 0 || facts.take(sentenceEnd + 1).terms().length < 12) continue
        if (match != null) return null
        match = facts.take(sentenceEnd + 1)
    }
    return match
}

private val matchingPhrases = listOf(
    Regex("保持不变|维持不变|保持恒定|维持恒定") to "保持不变",
    Regex("成正比|呈正比") to "成正比",
    Regex("成反比|呈反比") to "成反比",
    Regex("呈正相关关系|呈正相关") to "呈正相关",
    Regex("呈负相关关系|呈负相关") to "呈负相关"
)
private val optionalConditionLead = Regex("^当(?=[^,;:。！？!?]+时[,，])")
private val optionalTemporalComma = Regex("(^|[,;:。！？!?])([^,;:。！？!?]+[时后]),(?=记录|计算|检查|测量|观察)")
private val proseSpacing = Regex("(?<=[\u4e00-\u9fff,;:()])\\s+|\\s+(?=[\u4e00-\u9fff,;:()])")

internal fun knowledgePointKey(text: String): String {
    // Normalize presentation and a few equivalent phrases. Keep the wording and order of
    // conditions, variables, operators, quantities, and negation.
    val trimmed = text.trim()
    val terminal = trimmed.lastOrNull() ?: return ""
    // A trailing ASCII exclamation attached to a formula can be a factorial operator.
    val sentenceMark = terminal in "。！？.?" || terminal == '!' &&
        trimmed.getOrNull(trimmed.lastIndex - 1)?.let { it in '\u4e00'..'\u9fff' || it.isWhitespace() } == true
    val normalized = (if (sentenceMark) trimmed.dropLast(1) else trimmed).trimEnd()
        .replace('，', ',').replace('；', ';').replace('：', ':')
        .replace('（', '(').replace('）', ')')
        .replace(proseSpacing, "")
        .replace(optionalConditionLead, "")
        .replace(optionalTemporalComma, "$1$2")
    return matchingPhrases.fold(normalized) { value, (phrase, canonical) ->
        value.replace(phrase, canonical)
    }
}

internal fun applyCloudResult(raw: TextNote, result: CloudNoteResult): TextNote {
    val summary = requireNotNull(groundedPoint(raw.body, result.outline.summary, 580))
    require(result.outline.points.size in 1..6)
    val points = mutableListOf<TextNotePoint>()
    val seen = mutableSetOf<String>()
    for (claim in result.outline.points) {
        val point = groundedPoint(raw.body, claim, 260, result.course.associateBy { it.input.ref }) ?: continue
        if (seen.add(knowledgePointKey(point.text))) points.add(point)
    }
    require(points.isNotEmpty()) { "没有能够核对来源的知识点" }

    val eligible = raw.proofreadBlocks().map { it.ref }.toSet()
    val updates = result.proofread?.corrections.orEmpty().take(8).groupBy { it.ref }
    val proposed = raw.body.mapIndexed { index, block ->
        val ref = index + 1
        val text = updates[ref]?.singleOrNull()?.text?.trim()
        if (ref in eligible && text != null && safeRepair(block.text, text)) {
            block.copy(text = text, repaired = true)
        } else block
    }
    val rejected = mutableSetOf<Int>()
    for (i in 0 until raw.body.lastIndex) {
        val left = raw.body[i]
        val right = raw.body[i + 1]
        if (!continuesParagraph(left, right)) continue
        val revisedLeft = proposed[i].text
        val revisedRight = proposed[i + 1].text
        if (revisedLeft.endsParagraphSentence()) rejected += i
        if (overlapsContinuation(left.text, right.text, revisedLeft, revisedRight)) {
            val leftRepeats = overlapsContinuation(left.text, right.text, revisedLeft, right.text)
            val rightRepeats = overlapsContinuation(left.text, right.text, left.text, revisedRight)
            if (leftRepeats || !rightRepeats) rejected += i
            if (rightRepeats || !leftRepeats) rejected += i + 1
        }
    }
    val body = proposed.mapIndexed { index, block -> if (index in rejected) raw.body[index] else block }
    return raw.copy(body = body, summary = summary, keyPoints = points,
        related = points.any { point -> point.citations.any { it.noteId != null } },
        searchTopic = result.outline.searchTopic?.takeIf { it.length in 1..36 && it.none(Char::isISOControl) },
        supplements = result.supplements.take(3).filter { entry ->
            entry.text.isNotBlank() && entry.sources.isNotEmpty() && entry.sources.all(WebSource::valid)
        })
}

private fun safeRepair(old: String, new: String): Boolean {
    if (old == new || new.length !in old.length * 3 / 4..old.length + 18) return false
    val literals = Regex("[a-zA-Z0-9]+|[+÷×=<>%≤≥]|不|无|未|否|禁止|既|也|必须|只有|如果|则")
    fun tokens(s: String) = literals.findAll(s).map { it.value }.toList()
    if (tokens(old) != tokens(new)) return false
    val dp = IntArray(new.length + 1) { it }
    for ((i, a) in old.withIndex()) {
        var prev = dp[0]
        dp[0] = i + 1
        for ((j, b) in new.withIndex()) {
            val tmp = dp[j + 1]
            dp[j + 1] = minOf(tmp + 1, dp[j] + 1, prev + if (a == b) 0 else 1)
            prev = tmp
        }
    }
    return dp.last() <= maxOf(2, old.length / 4)
}
