package dev.similin.finlog.utils.receipt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReceiptNumberExtractorTest {

    private fun find(vararg lines: String) = ReceiptNumberExtractor.findIn(lines.toList())

    @Test
    fun readsEveryKindOfLabel() {
        val expected = mapOf(
            "Receipt No: 1042" to "1042",
            "Reciept number 1042" to "1042",
            "Bill No. A-1042" to "A-1042",
            "Bill#1042" to "1042",
            "Bill: 1042" to "1042",
            "TAX INVOICE NO : 2026/INV/7" to "2026/INV/7",
            "Invoice # INV-7" to "INV-7",
            "Inv. No: INV 1042" to "INV 1042",
            "Bill Ref No: 77" to "77",
            "Cash Memo No 331" to "331",
            "Voucher No: V12" to "V12",
            "Order ID: 99812" to "99812",
            "Txn ID 88213" to "88213",
            "Transaction Number: T-5521" to "T-5521",
            "Ref No: 634512" to "634512",
            "Token No: 23" to "23",
            "Bill No  1042  Date  16/12/2026" to "1042"
        )
        for ((line, number) in expected) assertEquals(number, find(line), line)
    }

    @Test
    fun readsThroughOcrMisreads() {
        assertEquals("1042", find("Bi11 N0: 1042"))
        assertEquals("1042", find("lnvoice No: 1042"))
    }

    @Test
    fun readsNumbersPrintedBelowTheirLabel() {
        assertEquals("1042", find("Bill No:", "1042"))
        assertEquals("1042", find("Date  Bill No", "16/12/2026  1042"))
    }

    @Test
    fun prefersTheReceiptsOwnNumber() {
        assertEquals("1042", find("Token No: 5", "Txn ID: 88213", "Order No: 12", "Bill No: 1042"))
    }

    @Test
    fun ignoresOtherNumbers() {
        for (line in listOf(
            "Bill Date: 16/12/2026", "Bill No: Date 16/12/2026", "Invoice: 16/12/2026", "Bill: 450.00", "Bill Amount 450",
            "Order Time: 19:45", "Order: 19:45", "Phone No: 9876543210", "GSTIN: 29ABCDE1234F1Z5", "Table No: 4",
            "Card No: 1234", "Bill To: Ravi", "Invoice November 2026", "Total Sales 450"
        )) {
            assertNull(find(line), line)
        }
        assertNull(find("Bill No:", "Masala Dosa 240.00"))
        assertNull(find("Bill No:", "16/12/2026"))
        assertNull(find("TAX INVOICE", "1042"))
    }
}
