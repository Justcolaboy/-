package com.justcolaboy.boardnote.data

import kotlinx.serialization.Serializable

@Serializable
internal data class FrameworkResponse(val nodes: List<FrameworkNode>)

@Serializable
internal data class FrameworkNode(val id: Int, val parent: Int, val title: String, val text: String,
    val evidence: List<CloudEvidence>)

@Serializable
internal data class FrameworkSource(val owner: String, val block: String, val page: Int = 0)

@Serializable
internal data class FrameworkCitation(val source: FrameworkSource, val quote: String)

@Serializable
internal data class SavedFrameworkNode(val id: Int, val parent: Int, val title: String, val text: String,
    val citations: List<FrameworkCitation>, val customTitle: String? = null, val customText: String? = null,
    val mastered: Boolean = false)

@Serializable
internal data class SavedFramework(val fingerprint: String, val selected: List<FrameworkSource>,
    val nodes: List<SavedFrameworkNode>)

internal data class FrameworkMaterial(val source: FrameworkSource, val label: String, val text: String)

internal fun frameworkFingerprint(materials: List<FrameworkMaterial>): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    for (material in materials) {
        for (value in listOf(material.source.owner, material.source.block, material.source.page.toString(), material.text)) {
            val bytes = value.encodeToByteArray()
            digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array())
            digest.update(bytes)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

internal fun buildFramework(response: FrameworkResponse, materials: List<FrameworkMaterial>, previous: SavedFramework?): SavedFramework {
    require(response.nodes.size in 1..20)
    val nodes = response.nodes.mapIndexed { index, node ->
        require(node.id == index + 1 && node.parent in 0 until node.id)
        require(node.title.trim().length in 1..60 && node.text.trim().length in 1..400 && node.evidence.size in 1..3)
        val citations = node.evidence.map { evidence ->
            val material = requireNotNull(materials.getOrNull(evidence.ref - 1))
            val quote = requireNotNull(evidence.quote)
            require(quote.length in 3..180 && quote.isNotBlank() && quote in material.text)
            FrameworkCitation(material.source, quote)
        }.distinct()
        SavedFrameworkNode(node.id, node.parent, node.title.trim(), node.text.trim(), citations)
    }
    // A source may support several concepts. Require a unique, exact evidence set on both sides.
    val old = previous?.nodes.orEmpty().groupBy { it.citations.toSet() }
    val fresh = nodes.groupBy { it.citations.toSet() }
    return SavedFramework(frameworkFingerprint(materials), materials.map { it.source }.distinct(), nodes.map { node ->
        val evidence = node.citations.toSet()
        val match = old[evidence]?.singleOrNull()?.takeIf { fresh[evidence]?.size == 1 && it.title == node.title }
        if (match == null) node else node.copy(customTitle = match.customTitle, customText = match.customText,
            mastered = match.mastered)
    })
}

internal fun frameworkInput(materials: List<FrameworkMaterial>): List<FrameworkMaterial> {
    val clean = materials.filter { it.text.isNotBlank() }.flatMap { material ->
        material.text.chunked(4000).map(String::trim).filter { it.isNotEmpty() }.map { material.copy(text = it) }
    }
    val size = createStudyInput(clean.map { StudyAnchor(it.source.owner, it.source.block, it.text) }).blocks.size
    return clean.take(size)
}
