package com.justcolaboy.boardnote.data

import kotlinx.serialization.Serializable

@Serializable
internal data class StudyAnchor(val noteId: String, val blockId: String, val text: String)
internal data class StudyInput(val blocks: List<CloudBlock>, val anchors: Map<Int, StudyAnchor>, val omitted: Boolean)
@Serializable
internal data class StudyCitation(val anchor: StudyAnchor, val quote: String)

@Serializable
internal data class StudyExplanation(val text: String, val evidence: List<CloudEvidence>)

@Serializable
internal data class StudyQuiz(val questions: List<StudyQuestion>)

@Serializable
internal data class StudyQuestion(
    val type: String, val stem: String, val choices: List<String>, val answer: String,
    val explanation: String, val topic: String, val evidence: List<CloudEvidence>
)

internal fun createStudyInput(original: List<StudyAnchor>): StudyInput {
    val anchors = linkedMapOf<Int, StudyAnchor>()
    var size = 0
    // Bound actual UTF-8 request size too, including control characters escaped in JSON.
    var byteBudget = 0
    val usable = original.filter { it.text.isNotBlank() }
    for (source in usable) {
        val text = source.text.trim()
        val bytes = text.encodeToByteArray().size + text.count { it.code < 32 } * 5 +
            text.count { it == '\\' || it == '"' } + 32
        if (size + text.length > 24_000 || byteBudget + bytes > 110_000 || anchors.size == 300) break
        anchors[anchors.size + 1] = source.copy(text = text)
        size += text.length
        byteBudget += bytes
    }
    return StudyInput(anchors.map { CloudBlock(it.key, it.value.text) }, anchors, anchors.size < usable.size)
}

internal fun StudyInput.citations(evidence: List<CloudEvidence>): List<StudyCitation> {
    if (evidence.size !in 1..3) return emptyList()
    return evidence.map { item ->
        val anchor = anchors[item.ref] ?: return emptyList()
        val quote = item.quote ?: return emptyList()
        if (quote.length !in 3..180 || quote.isBlank() || quote !in anchor.text) return emptyList()
        StudyCitation(anchor, quote)
    }.distinct()
}

internal fun StudyQuestion.validFor(type: String, input: StudyInput): Boolean {
    if (this.type != type || stem.isBlank() || stem.length > 1000 || answer.isBlank() || answer.length > 1000 ||
        explanation.isBlank() || explanation.length > 1800 || topic.isBlank() || topic.length > 80 ||
        input.citations(evidence).isEmpty()) return false
    val letters = ('A' until ('A' + choices.size)).toSet()
    return when (type) {
        "single", "multiple" -> choices.size == 4 && choices.all { it.isNotBlank() && it.length <= 400 } &&
            choices.map(String::trim).distinct().size == choices.size && answer.all { it in letters } &&
            answer == answer.toSortedSet().joinToString("") && if (type == "single") answer.length == 1 else answer.length >= 2
        "boolean" -> choices == listOf("正确", "错误") && answer in setOf("A", "B")
        "blank", "short", "calculation" -> choices.isEmpty()
        else -> false
    }
}

internal fun StudyQuiz.validFor(type: String, count: Int, input: StudyInput): Boolean =
    questions.size == count && questions.map { it.stem.trim() }.distinct().size == count &&
        questions.all { it.validFor(type, input) }

internal fun StudyQuestion.correct(answerText: String): Boolean? = when (type) {
    "single", "multiple", "boolean" -> answerText.toSet() == answer.toSet()
    else -> null
}

@Serializable
internal data class StudyAttempt(val id: String, val recorded: Long, val question: StudyQuestion, val response: String,
    val correct: Boolean?, val assessment: String? = null, val sources: List<StudyCitation>)

internal fun StudyAttempt.needsReview() = assessment == "需复习" || (assessment == null && correct == false)

internal fun weakStudyTopics(attempts: List<StudyAttempt>): List<Pair<String, Int>> =
    attempts.filter { it.needsReview() }.groupingBy { it.question.topic }.eachCount().toList()
        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })

internal fun examQuery(topic: String, year: String): String {
    require(topic.isNotBlank() && topic.none { it == '\n' || it == '\r' })
    require(year.isBlank() || year.matches(Regex("[0-9]{4}")))
    return listOf(topic.trim(), year.trim()).filter { it.isNotEmpty() }.joinToString(" ").also { require(it.length <= 80) }
}
