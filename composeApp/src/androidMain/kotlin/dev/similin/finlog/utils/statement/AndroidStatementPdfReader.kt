package dev.similin.finlog.utils.statement

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Android's own PdfRenderer only draws pages, and can't open locked files before
 * Android 15. PDFBox reads the text itself.
 */
class AndroidStatementPdfReader(private val context: Context) : StatementPdfReader {

    override suspend fun read(bytes: ByteArray, password: String?): List<StatementWord> = withContext(Dispatchers.IO) {
        PDFBoxResourceLoader.init(context)
        try {
            PDDocument.load(bytes, password.orEmpty()).use { document ->
                WordCollector().apply { getText(document) }.words
            }
        } catch (_: InvalidPasswordException) {
            throw StatementPasswordException(wasWrong = password != null)
        } catch (_: IOException) {
            throw StatementException("This PDF is damaged or uses a format FinLog can't open.")
        }
    }

    private class WordCollector : PDFTextStripper() {
        val words = mutableListOf<StatementWord>()

        init {
            sortByPosition = true
        }

        override fun writeString(text: String, positions: List<TextPosition>) {
            var word = mutableListOf<TextPosition>()
            fun endWord() {
                if (word.isNotEmpty()) {
                    words += StatementWord(
                        text = word.joinToString("") { it.unicode },
                        page = currentPageNo,
                        left = word.first().xDirAdj.toDouble(),
                        right = word.last().let { it.xDirAdj + it.widthDirAdj }.toDouble(),
                        y = word.first().yDirAdj.toDouble(),
                        height = word.maxOf { it.heightDir }.toDouble().coerceAtLeast(1.0)
                    )
                }
                word = mutableListOf()
            }
            for (position in positions) if (position.unicode.isNullOrBlank()) endWord() else word += position
            endWord()
        }
    }
}
