package dev.similin.finlog.utils.receipt

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals

class ReceiptRowAssemblerTest {

    /** Column by column, the order ML Kit tends to return blocks in. */
    private val columns = listOf(
        TextFragment("Subtotal", 150.0, 100.0, 200.0, 40.0),
        TextFragment("CGST 2.5%", 160.0, 150.0, 220.0, 40.0),
        TextFragment("TOTAL", 130.0, 200.0, 160.0, 40.0),
        TextFragment("400.00", 1400.0, 102.0, 140.0, 40.0),
        TextFragment("10.00", 1410.0, 151.0, 120.0, 40.0),
        TextFragment("410.00", 1400.0, 199.0, 140.0, 40.0)
    )
    private val rows = listOf("Subtotal  400.00", "CGST 2.5%  10.00", "TOTAL  410.00")

    private fun tilt(fragments: List<TextFragment>, degrees: Double): List<TextFragment> {
        val r = degrees * PI / 180
        return fragments.map {
            it.copy(
                centerX = it.centerX * cos(r) - it.centerY * sin(r),
                centerY = it.centerX * sin(r) + it.centerY * cos(r),
                angleDegrees = degrees
            )
        }
    }

    @Test
    fun joinsLabelsWithAmountsFromAnotherColumn() =
        assertEquals(rows, ReceiptRowAssembler.assemble(columns))

    @Test
    fun handlesTiltedAndSidewaysPhotos() {
        for (degrees in listOf(-8.0, 5.0, 90.0, 180.0)) {
            assertEquals(rows, ReceiptRowAssembler.assemble(tilt(columns, degrees)), "tilted by $degrees")
        }
    }

    @Test
    fun keepsTightlyStackedLinesApart() {
        val stacked = listOf(
            TextFragment("Cafe Aroma", 300.0, 100.0, 300.0, 40.0),
            TextFragment("MG Road", 300.0, 118.0, 200.0, 40.0)
        )
        assertEquals(listOf("Cafe Aroma", "MG Road"), ReceiptRowAssembler.assemble(stacked))
    }

    @Test
    fun emptyInput() = assertEquals(emptyList(), ReceiptRowAssembler.assemble(emptyList()))
}
