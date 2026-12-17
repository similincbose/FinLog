package dev.similin.finlog.utils.receipt

import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.ParsedReceipt
import dev.similin.finlog.data.models.RecognizedText
import kotlinx.datetime.LocalDate
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals

/** What ML Kit really returned for a photographed bill: tilted, out of order, and missing lone digits. */
class ScannedReceiptTest {

    @Test
    fun restaurantBillWithUnreadQuantities() {
        val receipt = parseFragments(restaurantBill)

        assertEquals("SRA 113416", receipt.receiptNumber)
        assertEquals(LocalDate(2026, 12, 12), receipt.date)
        assertEquals(inr(111410), receipt.subtotal)
        assertEquals(inr(5572), receipt.tax)
        assertEquals(inr(117000), receipt.total)
        assertEquals(
            listOf("BOTTLE WATER" to 2.0, "CHICKEN BIRIYANI" to 3.0, "FISH CURRY MEALS" to 1.0, "VEG MEALS" to 1.0),
            receipt.lineItems.map { it.name to it.quantity }
        )
        assertEquals(listOf<Money?>(inr(1905), inr(20000), inr(25700), inr(21900)), receipt.lineItems.map { it.unitPrice })
        assertEquals(listOf<Money?>(inr(3810), inr(60000), inr(25700), inr(21900)), receipt.lineItems.map { it.total })
    }

    private fun inr(minorUnits: Long) = Money(minorUnits, "INR")

    /** Each line is "text|x,y|x,y|x,y|x,y", with the corners clockwise from the text's own top-left. */
    private fun parseFragments(recorded: String): ParsedReceipt {
        val fragments = recorded.trimIndent().lines().map { line ->
            val parts = line.split("|")
            val corners = parts.takeLast(4).map { corner -> corner.split(",").map(String::toDouble) }
            val (topLeft, topRight, _, bottomLeft) = corners
            val dx = topRight[0] - topLeft[0]
            val dy = topRight[1] - topLeft[1]
            TextFragment(
                text = parts.dropLast(4).joinToString("|"),
                centerX = corners.sumOf { it[0] } / 4,
                centerY = corners.sumOf { it[1] } / 4,
                width = hypot(dx, dy),
                height = hypot(bottomLeft[0] - topLeft[0], bottomLeft[1] - topLeft[1]),
                angleDegrees = atan2(dy, dx) * 180 / PI
            )
        }
        val lines = ReceiptRowAssembler.assemble(fragments)
        return ReceiptParser.parse(RecognizedText(lines.joinToString("\n"), lines), "INR")
    }

    private val restaurantBill = """
        Bill No|327,1135|541,1108|549,1172|335,1199
        Waiter|335,1493|573,1476|577,1548|339,1565
        Table No|334,1370|627,1370|627,1445|334,1445
        Date & Time: 12-12-2026 1:28:30PM|326,1283|1757,1145|1764,1221|333,1359
        Dlsh|500,1690|616,1680|621,1740|505,1750
        : SRA 113416|791,1097|1279,1044|1286,1111|798,1164
        ; BJŲ|802,1458|997,1433|1005,1502|810,1527
        1 BOTTLE WATER|377,1871|1041,1832|1045,1912|381,1951
        HALF|507,2102|674,2093|677,2161|510,2170
        2 CHICKEN BIRIYANI|382,1984|1162,1946|1165,2022|385,2060
        Qty Rate|1274,1615|1654,1607|1655,1691|1275,1699
        3 FISH CURRY MEALS 1|391,2215|1377,2153|1382,2235|396,2297
        4 VEG MEALS|401,2327|930,2313|931,2386|402,2400
        TOTAL|1074,2452|1299,2452|1299,2520|1074,2520
        SGST|1140,2565|1313,2547|1319,2607|1146,2625
        CGST|1145,2681|1322,2661|1328,2721|1151,2741
        Round off|999,2804|1330,2766|1337,2833|1006,2871
        TOTAL AMOUNT PAYABLE|434,2999|1398,2933|1404,3026|440,3092
        19.05|1496,1794|1655,1779|1660,1838|1501,1853
        200.00|1486,1912|1687,1895|1691,1953|1490,1970
        257.00|1504,2135|1704,2122|1707,2179|1507,2192
        219.00|1513,2258|1712,2236|1718,2293|1519,2315
        Amount|1830,1590|2093,1577|2095,1633|1832,1646
        38.10|1936,1760|2100,1749|2103,1806|1939,1817
        600.00|1906,1875|2107,1867|2109,1926|1908,1934
        257.00|1921,2102|2120,2089|2123,2146|1924,2159
        219.00|1930,2220|2128,2203|2132,2259|1934,2276
        1114.10|1858,2394|2138,2374|2142,2439|1862,2459
        27.86|1944,2496|2146,2462|2157,2532|1955,2566
        27.86|1956,2603|2154,2587|2159,2652|1961,2668
        0.18|2036,2694|2160,2684|2164,2742|2040,2752
        1170.00|1828,2899|2176,2868|2183,2956|1835,2987
    """
}
