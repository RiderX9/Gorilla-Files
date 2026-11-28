package com.example.files.data.document

import android.graphics.Bitmap

sealed interface DocumentContent {
    data class Pdf(
        val session: PdfDocumentSession,
        val pageCount: Int
    ) : DocumentContent

    data class PdfPasswordRequired(
        val wrongPasswordAttempted: Boolean = false,
        val supportsNativeUnlock: Boolean = true
    ) : DocumentContent

    data class PagedFlowDocument(
        val formatLabel: String,
        val blocks: List<DocBlock>
    ) : DocumentContent

    data class Spreadsheet(
        val formatLabel: String,
        val sheets: List<SpreadsheetSheet>,
        val truncatedRowNotice: String? = null
    ) : DocumentContent

    data class Presentation(
        val formatLabel: String,
        val slides: List<PresentationSlide>
    ) : DocumentContent
}

sealed interface DocBlock {
    data class Heading(val text: String, val level: Int) : DocBlock
    data class Paragraph(val text: String, val isBold: Boolean = false, val isItalic: Boolean = false, val isMonospace: Boolean = false) : DocBlock
    data class BulletItem(val text: String, val indentLevel: Int = 0, val checkedState: Boolean? = null) : DocBlock
    data class CodeFence(val code: String, val language: String? = null) : DocBlock
    data class Quote(val text: String) : DocBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : DocBlock
    data class EmbeddedImage(val bitmap: Bitmap, val caption: String? = null) : DocBlock
    data object HorizontalDivider : DocBlock
}

data class SpreadsheetCell(
    val displayValue: String,
    val formula: String? = null,
    val isNumeric: Boolean = false,
    val isHeader: Boolean = false
)

data class SpreadsheetSheet(
    val name: String,
    val columnCount: Int,
    val rows: List<List<SpreadsheetCell>>
) {
    companion object {
        fun columnLabel(index: Int): String {
            var n = index + 1
            val sb = StringBuilder()
            while (n > 0) {
                val rem = (n - 1) % 26
                sb.append(('A'.code + rem).toChar())
                n = (n - 1) / 26
            }
            return sb.reverse().toString()
        }
    }
}

data class PresentationSlide(
    val slideNumber: Int,
    val title: String?,
    val bodyLines: List<String>,
    val tables: List<DocBlock.Table> = emptyList(),
    val images: List<Bitmap> = emptyList(),
    val backgroundArgb: Int? = null,
    val unsupportedElementsNotice: String? = null
)
