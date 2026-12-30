package com.justcolaboy.boardnote.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingOrderTest {
    @Test fun readsLeftThenRightWithUnevenRowsAndShortDiagramLabels() {
        val lines = listOf(
            box(216, 413, 482, 477), box(780, 413, 1187, 479),
            box(96, 488, 609, 545), box(714, 489, 975, 560), box(1172, 500, 1208, 539),
            box(97, 554, 522, 607), box(719, 562, 913, 635),
            box(99, 625, 539, 691), box(715, 631, 1028, 687),
            box(703, 690, 1082, 749), box(91, 697, 540, 759), box(1095, 712, 1263, 778),
            box(700, 766, 945, 826), box(72, 771, 660, 843), box(705, 793, 1347, 901),
            box(80, 839, 334, 905), box(376, 845, 468, 884), box(65, 897, 355, 966)
        )
        assertEquals(listOf(0, 2, 5, 7, 10, 13, 15, 16, 17, 1, 3, 4, 6, 8, 9, 11, 12, 14), readingOrder(lines))
    }

    @Test fun readsFullWidthHeadingsBetweenColumnSections() {
        val heading = box(0, 0, 400, 20)
        val section = (0..2).flatMap { row ->
            val y = 40 + row * 28
            listOf(box(5, y, 175, y + 20), box(235, y, 400, y + 20))
        }
        val nextHeading = box(0, 142, 400, 162)
        val nextSection = section.map { it.copy(top = it.top + 140, bottom = it.bottom + 140) }

        assertEquals(
            listOf(0, 1, 3, 5, 2, 4, 6, 7, 8, 10, 12, 9, 11, 13),
            readingOrder(listOf(heading) + section + nextHeading + nextSection)
        )
    }

    @Test fun preservesIndentedTextAndSmallFormulaFragments() {
        val indented = (0..7).map { row ->
            val start = if (row % 2 == 0) 0 else 52
            box(start, row * 28, 300, row * 28 + 20)
        }
        val matrix = (0..4).flatMap { row ->
            listOf(box(0, row * 24, 32, row * 24 + 20), box(90, row * 24, 115, row * 24 + 20))
        }
        assertEquals(indented.indices.toList(), readingOrder(indented))
        assertEquals(matrix.indices.toList(), readingOrder(matrix))
    }

    private fun box(left: Int, top: Int, right: Int, bottom: Int) =
        ReadingBounds(left.toDouble(), top.toDouble(), right.toDouble(), bottom.toDouble())
}
