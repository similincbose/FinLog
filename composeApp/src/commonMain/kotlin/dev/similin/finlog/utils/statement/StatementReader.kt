package dev.similin.finlog.utils.statement

/** Works out what kind of file was picked and reads it. The file never leaves the phone. */
class StatementReader(private val pdfReader: StatementPdfReader) {

    suspend fun read(bytes: ByteArray, password: String?, currencyCode: String): Statement {
        val head = bytes.take(1024).toByteArray().decodeToString()
        return when {
            "%PDF" in head -> StatementPdfParser.parse(pdfReader.read(bytes, password), currencyCode)
            head.startsWith("PK") || (bytes.size > 1 && bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte()) ->
                throw StatementException("This is an Excel file. Download the statement as PDF or CSV instead.")
            '\u0000' in head -> throw StatementException("FinLog can read PDF and CSV statements. This is another kind of file.")
            else -> StatementCsvParser.parse(bytes.decodeToString(), currencyCode)
        }
    }
}
