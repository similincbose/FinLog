package dev.similin.finlog.utils.receipt

import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.ReceiptField
import dev.similin.finlog.data.models.RecognizedText
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReceiptParserTest {

    private fun parse(text: String, currency: String = "INR") =
        text.trimIndent().lines().let { ReceiptParser.parse(RecognizedText(text, it), currency) }

    private fun inr(minorUnits: Long) = Money(minorUnits, "INR")

    private fun amount(line: String, currency: String = "INR") =
        MoneyTextExtractor.lastAmountOn(line, currency)?.minorUnits

    @Test
    fun restaurantBill() {
        val receipt = parse(
            """
            TAX INVOICE
            Cafe Aroma
            12 MG Road, Bengaluru 560001
            Ph: 9876543210
            GSTIN: 29ABCDE1234F1Z5
            Bill No: A-1042  Date: 16-Dec-26 19:45
            Table 12  Cashier: Ravi
            Item  Qty  Rate  Total
            Masala Dosa  2  120.00  240.00
            1 x Filter Coffee  160.00
            Total Items: 2
            Subtotal  400.00
            CGST @2.5%  10.00
            SGST @2.5%  10.00
            Grand Total  Rs.420.00
            Paid by UPI
            """
        )
        assertEquals("Cafe Aroma", receipt.merchant)
        assertEquals(LocalDate(2026, 12, 16), receipt.date)
        assertEquals("A-1042", receipt.receiptNumber)
        assertEquals(inr(40000), receipt.subtotal)
        assertEquals(inr(2000), receipt.tax)
        assertEquals(inr(42000), receipt.total)
        assertEquals("UPI", receipt.paymentMethodGuess)
        assertFalse(receipt.hasValidationWarning)

        assertEquals(listOf("Masala Dosa", "Filter Coffee"), receipt.lineItems.map { it.name })
        assertEquals(listOf(2.0, 1.0), receipt.lineItems.map { it.quantity })
        assertEquals(inr(12000), receipt.lineItems[0].unitPrice)
        assertEquals(listOf(inr(24000), inr(16000)), receipt.lineItems.map { it.total })
    }

    @Test
    fun supermarketBillWithNamesOnTheirOwnLine() {
        val receipt = parse(
            """
            Fresh Mart
            CASH MEMO
            Description  Qty  Price  Amount
            Basmati Rice 1kg
            2 x 95.50  191.00
            Tomato
            0.500  40.00  20.00
            T0TAL  211.00
            Cash  500.00
            Change  289.00
            """
        )
        assertEquals("Fresh Mart", receipt.merchant)
        assertEquals(inr(21100), receipt.total)
        assertEquals("Cash", receipt.paymentMethodGuess)
        assertEquals(listOf("Basmati Rice 1kg", "Tomato"), receipt.lineItems.map { it.name })
        assertEquals(listOf(2.0, 0.5), receipt.lineItems.map { it.quantity })
    }

    @Test
    fun serialNumbersAreNotQuantities() {
        for (heading in listOf("Sl  Dish  Qty  Rate  Amount", "")) {
            val receipt = parse(
                """
                SALKARA
                Bill No  : SRA 113416
                Table No  : 3
                $heading
                1  BOTTLE WATER  2  19.05  38.10
                2  CHICKEN BIRIYANI  3  200.00  600.00
                HALF
                3  FISH CURRY MEALS  1  257.00  257.00
                4  VEG MEALS  1  219.00  219.00
                TOTAL  1114.10
                TOTAL AMOUNT PAYABLE  1170.00
                """
            )
            assertEquals(
                listOf("BOTTLE WATER", "CHICKEN BIRIYANI", "FISH CURRY MEALS", "VEG MEALS"),
                receipt.lineItems.map { it.name }
            )
            assertEquals(listOf<Double?>(2.0, 3.0, 1.0, 1.0), receipt.lineItems.map { it.quantity })
            assertEquals(inr(117000), receipt.total)
        }
    }

    @Test
    fun otherQuantityLayouts() {
        fun items(text: String) = parse(text).lineItems.map { it.name to it.quantity }

        assertEquals(listOf("Coffee" to 2.0, "Dosa" to 1.0), items("2 Coffee 160.00\n1 Dosa 120.00"))
        assertEquals(listOf("Coffee" to 1.0, "Dosa" to 2.0), items("1 x Coffee 80.00\n2 x Dosa 240.00"))
        assertEquals(listOf("Coffee" to 3.0, "Dosa" to 2.0), items("1. Coffee 3 240.00\n2. Dosa 2 240.00"))
        assertEquals(listOf("7 UP" to null, "Dosa" to null), items("7 UP 40.00\nDosa 120.00"))
        assertEquals(listOf("Coffee" to 2.0), items("Sr No  Item  Qty  Amount\n1  Coffee  2  160.00"))
    }

    @Test
    fun plainTotalIsOnlyTheSubtotalWhenItAddsUp() {
        assertEquals(inr(40000), parse("Cafe\nTotal 400.00\nCGST 10.00\nSGST 10.00\nNet Payable 420.00").subtotal)
        assertNull(parse("Cafe\nTotal 250.00\nCGST 10.00\nNet Payable 420.00").subtotal)
        assertNull(parse("Cafe\nDosa 420.00\nTotal 420.00").subtotal)
    }

    @Test
    fun totalIsNotConfusedWithOtherTotals() {
        val receipt = parse(
            """
            Corner Store
            Total Qty 14
            Total Savings 900.00
            Total 450.00
            Total Tax 21.43
            """
        )
        assertEquals(inr(45000), receipt.total)
        assertEquals(inr(2143), receipt.tax)
    }

    @Test
    fun amountOnTheLineBelowItsLabel() =
        assertEquals(inr(45000), parse("Corner Store\nTOTAL\n₹ 450.00").total)

    @Test
    fun missingFieldsStayEmptyAndAreFlagged() {
        val receipt = parse("Corner Store\nGSTIN: 29ABCDE1234F1Z5\nCashier: Ravi\nOccupied")
        assertNull(receipt.total)
        assertNull(receipt.tax)
        assertNull(receipt.paymentMethodGuess)
        assertTrue(receipt.lineItems.isEmpty())
        assertTrue(ReceiptField.TOTAL in receipt.uncertainFields)
    }

    @Test
    fun mismatchedTotalIsFlagged() {
        val receipt = parse("Corner Store\nSubtotal 400.00\nTax 20.00\nTotal 920.00")
        assertTrue(receipt.hasValidationWarning)
        assertTrue(ReceiptField.TOTAL in receipt.uncertainFields)
    }

    @Test
    fun readsAmounts() {
        assertEquals(124800, amount("Total: Rs. 1,248.00"))
        assertEquals(124800, amount("Total 1, 248. 00"))
        assertEquals(124800, amount("Total 1.248.00"))
        assertEquals(12480000, amount("Total ₹1,24,800"))
        assertEquals(124850, amount("Summe 1.248,50", "EUR"))
        assertEquals(1250, amount("Summe 12,50", "EUR"))
        assertEquals(45000, amount("Total 450.OO"))
        assertEquals(45000, amount("Total F450.00"))
        assertEquals(45000, amount("Total 450/-"))
        assertEquals(45000, amount("Total 450.00 (3 items)"))
        assertEquals(399, amount("Milk 3.99T", "USD"))
    }

    @Test
    fun ignoresNumbersThatAreNotAmounts() {
        for (line in listOf("GST 18%", "16/12/2026", "19:45", "16.12.2026", "29ABCDE1234F1Z5", "98-76")) {
            assertNull(amount(line), line)
        }
    }

    @Test
    fun readsDates() {
        val expected = LocalDate(2026, 12, 16)
        for (text in listOf(
            "16/12/2026", "16.12.26", "16 / 12 / 2026", "2026-12-16", "2026/12/16", "12/16/2026",
            "16-Dec-2026", "16 Dec'26", "16th December, 2026", "Dec 16, 2026", "Date:16/12/2026 19:45"
        )) {
            assertEquals(expected, ReceiptDateExtractor.findFirst(listOf(text)), text)
        }
    }
}
