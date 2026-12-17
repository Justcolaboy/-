package com.justcolaboy.boardnote.data

import com.justcolaboy.boardnote.data.model.ContentBlock
import com.justcolaboy.boardnote.data.model.Relation
import com.justcolaboy.boardnote.data.model.ResultDocument
import kotlinx.serialization.Serializable

@Serializable
internal data class BoardLink(val from: String, val edge: Relation) {
    val pending get() = edge.status != "confirmed" && edge.status != "manual"
    fun matches(other: BoardLink) = from == other.from && edge.to == other.edge.to ||
        (edge.type == "link" || other.edge.type == "link") && from == other.edge.to && edge.to == other.from
}

internal fun ResultDocument.links(): List<BoardLink> {
    val ids = blocks.map { it.id }.toSet()
    return blocks.flatMap { b -> b.relations.filter { it.to != b.id && it.to in ids }.map { BoardLink(b.id, it) } }
}

internal fun ResultDocument.withLinks(links: List<BoardLink>): ResultDocument {
    val bySource = links.groupBy({ it.from }, { it.edge })
    return copy(blocks = blocks.map { it.copy(relations = bySource[it.id].orEmpty()) })
}

internal enum class LinkAction { ADD, CONFIRM, DELETE, REVERSE }

internal fun ResultDocument.editLinks(action: LinkAction, link: BoardLink): List<BoardLink> {
    val current = links().toMutableList()
    val target = link.edge.to
    require(target != link.from && blocks.any { it.id == link.from } && blocks.any { it.id == target })
    if (action != LinkAction.ADD) require(current.remove(link)) { "关系已变更" }
    val next = when (action) {
        LinkAction.DELETE -> return current
        LinkAction.CONFIRM -> {
            require(link.pending)
            link.copy(edge = link.edge.copy(status = "confirmed"))
        }
        LinkAction.REVERSE -> {
            require(link.edge.type == "arrow")
            BoardLink(target, link.edge.copy(to = link.from, status = "manual", polyline = link.edge.polyline.reversed()))
        }
        LinkAction.ADD -> {
            require(link.edge.type in setOf("arrow", "link"))
            BoardLink(link.from, Relation(target, link.edge.type, 1f, "manual"))
        }
    }
    require(current.none { it.matches(next) }) { "这两个内容块已有相同关系" }
    return current + next
}

internal fun ContentBlock.linkLabel() = editableText.joinToString(" ").trim().ifEmpty { "第 $order 块" }

internal data class ReadingLink(val from: String, val to: String, val arrow: Boolean, val fromId: String, val toId: String)

internal fun ResultDocument.readingLinks(): List<ReadingLink> {
    val byId = blocks.associateBy { it.id }
    return links().filterNot { it.pending }.map {
        ReadingLink(byId.getValue(it.from).linkLabel(), byId.getValue(it.edge.to).linkLabel(),
            it.edge.type == "arrow", it.from, it.edge.to)
    }
}
