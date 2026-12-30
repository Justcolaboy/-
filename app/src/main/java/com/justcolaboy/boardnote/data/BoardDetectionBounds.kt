package com.justcolaboy.boardnote.data

import kotlin.math.ceil
import kotlin.math.floor

internal data class BoardDetectionBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

internal fun boardDetectionBounds(width: Int, height: Int, quad: List<Pair<Double, Double>>): BoardDetectionBounds? {
    if (width < 32 || height < 32 || quad.size != 4 ||
        quad.any { (x, y) -> !x.isFinite() || !y.isFinite() }) return null
    val left = floor(quad.minOf { it.first }).toInt().coerceIn(0, width)
    val right = ceil(quad.maxOf { it.first }).toInt().coerceIn(0, width)
    val top = floor(quad.minOf { it.second }).toInt().coerceIn(0, height)
    val bottom = ceil(quad.maxOf { it.second }).toInt().coerceIn(0, height)
    return if (right - left >= 32 && bottom - top >= 32) BoardDetectionBounds(left, top, right, bottom) else null
}