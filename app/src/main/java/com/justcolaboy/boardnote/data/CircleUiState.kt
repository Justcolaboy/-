package com.justcolaboy.boardnote.data

internal enum class CirclePage { List, Feed, Detail, Publish }

internal data class CircleSelection(
    val page: CirclePage = CirclePage.List,
    val circle: String? = null,
    val post: String? = null,
    val note: String? = null,
    val image: Boolean = false
) {
    fun feed(id: String) = CircleSelection(CirclePage.Feed, circle = id)
    fun detail(id: String) = copy(page = CirclePage.Detail, post = id, note = null, image = false)
    fun publish(id: String? = null) = CircleSelection(CirclePage.Publish, circle = circle, note = id)
    fun selectNote(id: String) = copy(note = id, image = false)
    fun back() = when (page) {
        CirclePage.Detail, CirclePage.Publish -> circle?.let { CircleSelection(CirclePage.Feed, circle = it) } ?: CircleSelection()
        CirclePage.Feed -> CircleSelection()
        CirclePage.List -> this
    }
}

internal fun circlePreview(text: String, limit: Int = 120): String =
    circleBody(text)
        .replace(Regex("\\s+"), " ").trim().let { if (it.length > limit) it.take(limit) + "…" else it }

internal fun circleBody(text: String): String = text.removePrefix("板书笔记\n\n正文\n\n")
