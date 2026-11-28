package com.example.files.data.document

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.util.Xml
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.domain.model.FileItem
import com.example.files.domain.repository.VaultRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.withContext
import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVParser
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.extractor.WordExtractor
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.WorkbookFactory
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.poi.xslf.usermodel.XSLFPictureShape
import org.apache.poi.xslf.usermodel.XSLFTable
import org.apache.poi.xslf.usermodel.XSLFTextShape
import org.apache.poi.xwpf.usermodel.IBodyElement
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.apache.poi.xwpf.usermodel.XWPFParagraph
import org.apache.poi.xwpf.usermodel.XWPFTable
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableBody
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableHead
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemMarker
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.node.*
import org.commonmark.parser.Parser
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OfficeAndMarkdownParser @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vaultRepository: VaultRepository,
    private val pdfSessionManager: PdfSessionManager,
    private val dispatchers: DispatcherProvider
) {

    companion object {
        private const val MAX_SPREADSHEET_ROWS = 5_000
        private const val MAX_SPREADSHEET_COLS = 100
    }

    suspend fun parseDocument(item: FileItem, pdfPassword: String? = null): AppResult<DocumentContent> =
        withContext(dispatchers.io) {
            val ext = FileCategoryClassifier.extensionOf(item.name).lowercase(Locale.ROOT)
            if (ext == "pdf") {
                return@withContext pdfSessionManager.openPdf(item, pdfPassword)
            }

            try {
                openInputStream(item).use { rawStream ->
                    val buffered = BufferedInputStream(rawStream, 64 * 1024)
                    when (ext) {
                        "docx" -> AppResult.Success(parseDocx(buffered))
                        "doc" -> AppResult.Success(parseDocLegacy(buffered))
                        "odt" -> AppResult.Success(parseOdt(buffered))
                        "rtf" -> AppResult.Success(parseRtf(buffered))
                        "xlsx", "xls" -> AppResult.Success(parseExcelWorkbook(buffered, ext.uppercase()))
                        "csv", "tsv" -> AppResult.Success(parseCsvOrTsv(buffered, isTsv = ext == "tsv"))
                        "ods" -> AppResult.Success(parseOds(buffered))
                        "pptx" -> AppResult.Success(parsePptx(buffered))
                        "odp" -> AppResult.Success(parseOdp(buffered))
                        "md", "markdown" -> AppResult.Success(parseMarkdown(buffered))
                        else -> AppResult.Error("Preview isn’t available for .$ext documents. Choose Open with to use an external app.")
                    }
                }
            } catch (oom: OutOfMemoryError) {
                System.gc()
                AppResult.Error("This document is too large to render in memory. Use Open with to view in a dedicated office app.")
            } catch (t: Throwable) {
                AppResult.Error(t.message ?: "This document couldn’t be opened.", t)
            }
        }

    private suspend fun openInputStream(item: FileItem): InputStream {
        if (item.isVaultItem && item.vaultId != null) {
            return when (val res = vaultRepository.openDecryptedStream(item.vaultId)) {
                is AppResult.Success -> res.data
                is AppResult.Error -> throw IllegalStateException(res.message)
            }
        }
        if (!item.uriString.isNullOrBlank() && item.uriString.startsWith("content://")) {
            return context.contentResolver.openInputStream(Uri.parse(item.uriString))
                ?: throw IllegalStateException("Cannot open content stream")
        }
        val f = File(item.path)
        if (!f.exists()) throw IllegalStateException("File does not exist")
        return FileInputStream(f)
    }

    private fun parseDocx(stream: InputStream): DocumentContent.PagedFlowDocument {
        XWPFDocument(stream).use { doc ->
            val blocks = ArrayList<DocBlock>()
            for (elem: IBodyElement in doc.bodyElements) {
                when (elem) {
                    is XWPFParagraph -> {
                        val text = elem.text?.trim().orEmpty()
                        val styleId = elem.style?.lowercase(Locale.ROOT).orEmpty()
                        if (text.isNotEmpty()) {
                            when {
                                styleId.startsWith("heading") || styleId == "title" -> {
                                    val lvl = styleId.filter { it.isDigit() }.toIntOrNull()?.coerceIn(1, 4) ?: 1
                                    blocks.add(DocBlock.Heading(text, lvl))
                                }
                                elem.numID != null -> {
                                    val indent = elem.numIlvl?.toInt()?.coerceIn(0, 4) ?: 0
                                    blocks.add(DocBlock.BulletItem(text, indentLevel = indent))
                                }
                                else -> {
                                    val anyBold = elem.runs.any { it.isBold }
                                    val anyItalic = elem.runs.any { it.isItalic }
                                    blocks.add(DocBlock.Paragraph(text, isBold = anyBold, isItalic = anyItalic))
                                }
                            }
                        }
                        for (run in elem.runs) {
                            for (pic in run.embeddedPictures) {
                                val bytes = pic.pictureData?.data ?: continue
                                decodeDownsampledBitmap(bytes, 1200)?.let { bmp ->
                                    blocks.add(DocBlock.EmbeddedImage(bmp, pic.description))
                                }
                            }
                        }
                    }

                    is XWPFTable -> {
                        val tableRows = elem.rows.map { r ->
                            r.tableCells.map { it.text?.trim().orEmpty() }
                        }
                        if (tableRows.isNotEmpty()) {
                            blocks.add(
                                DocBlock.Table(
                                    headers = tableRows.first(),
                                    rows = tableRows.drop(1)
                                )
                            )
                        }
                    }
                }
            }
            if (blocks.isEmpty()) {
                blocks.add(DocBlock.Paragraph("(Empty document)", isItalic = true))
            }
            return DocumentContent.PagedFlowDocument(formatLabel = "DOCX", blocks = blocks)
        }
    }

    private fun parseDocLegacy(stream: InputStream): DocumentContent.PagedFlowDocument {
        HWPFDocument(stream).use { doc ->
            WordExtractor(doc).use { extractor ->
                val blocks = extractor.paragraphText
                    .map { it.replace("\r", "").gsubControlChars().trim() }
                    .filter { it.isNotEmpty() }
                    .map { DocBlock.Paragraph(it) }
                return DocumentContent.PagedFlowDocument(
                    formatLabel = "DOC",
                    blocks = blocks.ifEmpty { listOf(DocBlock.Paragraph("(Empty document)", isItalic = true)) }
                )
            }
        }
    }

    private fun String.gsubControlChars(): String =
        buildString(length) {
            for (c in this@gsubControlChars) {
                if (c == '\n' || c == '\t' || c >= ' ') append(c)
            }
        }

    private fun parseOdt(stream: InputStream): DocumentContent.PagedFlowDocument {
        val contentXml = extractZipEntryBytes(stream, "content.xml")
            ?: throw IllegalArgumentException("Invalid ODT file (missing content.xml)")
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(contentXml.inputStream(), "UTF-8")

        val blocks = ArrayList<DocBlock>()
        var event = parser.eventType
        var inList = false
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "list" -> inList = true
                    "h" -> {
                        val lvl = parser.getAttributeValue(null, "outline-level")?.toIntOrNull()?.coerceIn(1, 4) ?: 2
                        val txt = readElementText(parser).trim()
                        if (txt.isNotEmpty()) blocks.add(DocBlock.Heading(txt, lvl))
                    }
                    "p" -> {
                        val txt = readElementText(parser).trim()
                        if (txt.isNotEmpty()) {
                            if (inList) blocks.add(DocBlock.BulletItem(txt))
                            else blocks.add(DocBlock.Paragraph(txt))
                        }
                    }
                }
            } else if (event == XmlPullParser.END_TAG && parser.name == "list") {
                inList = false
            }
            event = parser.next()
        }
        return DocumentContent.PagedFlowDocument(
            formatLabel = "ODT",
            blocks = blocks.ifEmpty { listOf(DocBlock.Paragraph("(Empty document)", isItalic = true)) }
        )
    }

    private fun parseRtf(stream: InputStream): DocumentContent.PagedFlowDocument {
        val raw = stream.bufferedReader(StandardCharsets.ISO_8859_1).readText()
        val sb = StringBuilder()
        var i = 0
        var braceDepth = 0
        var skipGroupDepth = -1
        while (i < raw.length) {
            val ch = raw[i]
            when (ch) {
                '{' -> {
                    braceDepth++
                    if (raw.startsWith("{\\*", i) || raw.startsWith("{\\fonttbl", i) ||
                        raw.startsWith("{\\colortbl", i) || raw.startsWith("{\\stylesheet", i) ||
                        raw.startsWith("{\\pict", i)
                    ) {
                        if (skipGroupDepth == -1) skipGroupDepth = braceDepth
                    }
                    i++
                }
                '}' -> {
                    if (braceDepth == skipGroupDepth) skipGroupDepth = -1
                    braceDepth = (braceDepth - 1).coerceAtLeast(0)
                    i++
                }
                '\\' -> {
                    if (i + 1 < raw.length && (raw[i + 1] == '\\' || raw[i + 1] == '{' || raw[i + 1] == '}')) {
                        if (skipGroupDepth == -1) sb.append(raw[i + 1])
                        i += 2
                    } else if (i + 3 < raw.length && raw[i + 1] == '\'') {
                        val hex = raw.substring(i + 2, i + 4)
                        val code = hex.toIntOrNull(16)
                        if (code != null && skipGroupDepth == -1) sb.append(code.toChar())
                        i += 4
                    } else {
                        var j = i + 1
                        while (j < raw.length && raw[j].isLetter()) j++
                        val word = raw.substring(i + 1, j)
                        while (j < raw.length && (raw[j].isDigit() || raw[j] == '-')) j++
                        if (j < raw.length && raw[j] == ' ') j++
                        if (skipGroupDepth == -1) {
                            when (word) {
                                "par", "line" -> sb.append('\n')
                                "tab" -> sb.append('\t')
                            }
                        }
                        i = j
                    }
                }
                '\r', '\n' -> i++
                else -> {
                    if (skipGroupDepth == -1) sb.append(ch)
                    i++
                }
            }
        }
        val paragraphs = sb.toString()
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { DocBlock.Paragraph(it) }
        return DocumentContent.PagedFlowDocument(
            formatLabel = "RTF",
            blocks = paragraphs.ifEmpty { listOf(DocBlock.Paragraph("(Empty document)", isItalic = true)) }
        )
    }

    private fun parseExcelWorkbook(stream: InputStream, formatLabel: String): DocumentContent.Spreadsheet {
        WorkbookFactory.create(stream).use { workbook ->
            val formatter = DataFormatter(Locale.getDefault())
            val evaluator = runCatching { workbook.creationHelper.createFormulaEvaluator() }.getOrNull()
            val sheets = ArrayList<SpreadsheetSheet>()
            var truncatedNotice: String? = null

            for (sIdx in 0 until workbook.numberOfSheets) {
                val sheet = workbook.getSheetAt(sIdx)
                val lastRowNum = sheet.lastRowNum
                if (lastRowNum >= MAX_SPREADSHEET_ROWS) {
                    truncatedNotice = "Showing first $MAX_SPREADSHEET_ROWS rows"
                }
                val rowLimit = lastRowNum.coerceAtMost(MAX_SPREADSHEET_ROWS - 1)
                var maxCols = 0
                val parsedRows = ArrayList<List<SpreadsheetCell>>()

                for (rIdx in 0..rowLimit) {
                    val row = sheet.getRow(rIdx)
                    if (row == null) {
                        parsedRows.add(emptyList())
                        continue
                    }
                    val lastCell = row.lastCellNum.toInt().coerceIn(0, MAX_SPREADSHEET_COLS)
                    if (lastCell > maxCols) maxCols = lastCell
                    val cells = ArrayList<SpreadsheetCell>(lastCell)
                    for (cIdx in 0 until lastCell) {
                        val cell = row.getCell(cIdx)
                        if (cell == null) {
                            cells.add(SpreadsheetCell(""))
                        } else {
                            val isFormula = cell.cellType == CellType.FORMULA
                            val rawFormula = if (isFormula) {
                                runCatching { "=${cell.cellFormula}" }.getOrNull()
                            } else null
                            val effectiveType = if (isFormula) cell.cachedFormulaResultType else cell.cellType
                            val display = runCatching {
                                if (evaluator != null && isFormula) {
                                    formatter.formatCellValue(cell, evaluator)
                                } else {
                                    formatter.formatCellValue(cell)
                                }
                            }.getOrDefault("")
                            cells.add(
                                SpreadsheetCell(
                                    displayValue = display,
                                    formula = rawFormula,
                                    isNumeric = effectiveType == CellType.NUMERIC,
                                    isHeader = rIdx == 0 && display.isNotBlank()
                                )
                            )
                        }
                    }
                    parsedRows.add(cells)
                }

                // Trim trailing completely blank rows
                while (parsedRows.isNotEmpty() && parsedRows.last().all { it.displayValue.isBlank() }) {
                    parsedRows.removeAt(parsedRows.lastIndex)
                }

                sheets.add(
                    SpreadsheetSheet(
                        name = sheet.sheetName ?: "Sheet${sIdx + 1}",
                        columnCount = maxCols.coerceAtLeast(1),
                        rows = parsedRows
                    )
                )
            }
            return DocumentContent.Spreadsheet(
                formatLabel = formatLabel,
                sheets = sheets,
                truncatedRowNotice = truncatedNotice
            )
        }
    }

    private fun parseCsvOrTsv(stream: InputStream, isTsv: Boolean): DocumentContent.Spreadsheet {
        val format = if (isTsv) CSVFormat.TDF else CSVFormat.DEFAULT
        InputStreamReader(stream, StandardCharsets.UTF_8).use { reader ->
            CSVParser(reader, format).use { csv ->
                val rows = ArrayList<List<SpreadsheetCell>>()
                var maxCols = 0
                var truncatedNotice: String? = null
                var rIdx = 0
                for (record in csv) {
                    if (rIdx >= MAX_SPREADSHEET_ROWS) {
                        truncatedNotice = "Showing first $MAX_SPREADSHEET_ROWS rows"
                        break
                    }
                    val colCount = record.size().coerceAtMost(MAX_SPREADSHEET_COLS)
                    if (colCount > maxCols) maxCols = colCount
                    val cells = (0 until colCount).map { cIdx ->
                        val raw = record.get(cIdx) ?: ""
                        val numeric = raw.isNotBlank() && raw.trim().toDoubleOrNull() != null
                        SpreadsheetCell(
                            displayValue = raw,
                            formula = if (raw.startsWith("=")) raw else null,
                            isNumeric = numeric && rIdx > 0,
                            isHeader = rIdx == 0
                        )
                    }
                    rows.add(cells)
                    rIdx++
                }
                return DocumentContent.Spreadsheet(
                    formatLabel = if (isTsv) "TSV" else "CSV",
                    sheets = listOf(
                        SpreadsheetSheet(
                            name = "Sheet1",
                            columnCount = maxCols.coerceAtLeast(1),
                            rows = rows
                        )
                    ),
                    truncatedRowNotice = truncatedNotice
                )
            }
        }
    }

    private fun parseOds(stream: InputStream): DocumentContent.Spreadsheet {
        val contentXml = extractZipEntryBytes(stream, "content.xml")
            ?: throw IllegalArgumentException("Invalid ODS spreadsheet (missing content.xml)")
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(contentXml.inputStream(), "UTF-8")

        val sheets = ArrayList<SpreadsheetSheet>()
        var currentSheetName = "Sheet1"
        var currentRows = ArrayList<List<SpreadsheetCell>>()
        var currentRow = ArrayList<SpreadsheetCell>()
        var maxCols = 0
        var inTable = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "table" -> {
                        inTable = true
                        currentSheetName = parser.getAttributeValue(null, "name") ?: "Sheet${sheets.size + 1}"
                        currentRows = ArrayList()
                        maxCols = 0
                    }
                    "table-row" -> {
                        if (inTable) currentRow = ArrayList()
                    }
                    "table-cell" -> {
                        if (inTable) {
                            val repeat = parser.getAttributeValue(null, "number-columns-repeated")
                                ?.toIntOrNull()?.coerceIn(1, 32) ?: 1
                            val formula = parser.getAttributeValue(null, "formula")
                            val valType = parser.getAttributeValue(null, "value-type")
                            val text = readElementText(parser).trim()
                            val cell = SpreadsheetCell(
                                displayValue = text,
                                formula = formula,
                                isNumeric = valType == "float" || valType == "currency" || valType == "percentage",
                                isHeader = currentRows.isEmpty() && text.isNotBlank()
                            )
                            val countToAdd = if (text.isEmpty() && formula == null) repeat.coerceAtMost(8) else repeat
                            repeat(countToAdd) {
                                if (currentRow.size < MAX_SPREADSHEET_COLS) currentRow.add(cell)
                            }
                        }
                    }
                }
            } else if (event == XmlPullParser.END_TAG) {
                when (parser.name) {
                    "table-row" -> {
                        if (inTable && currentRows.size < MAX_SPREADSHEET_ROWS) {
                            while (currentRow.isNotEmpty() && currentRow.last().displayValue.isBlank()) {
                                currentRow.removeAt(currentRow.lastIndex)
                            }
                            if (currentRow.size > maxCols) maxCols = currentRow.size
                            if (currentRow.isNotEmpty() || currentRows.isNotEmpty()) {
                                currentRows.add(currentRow)
                            }
                        }
                    }
                    "table" -> {
                        if (inTable) {
                            inTable = false
                            sheets.add(
                                SpreadsheetSheet(
                                    name = currentSheetName,
                                    columnCount = maxCols.coerceAtLeast(1),
                                    rows = currentRows
                                )
                            )
                        }
                    }
                }
            }
            event = parser.next()
        }
        return DocumentContent.Spreadsheet(formatLabel = "ODS", sheets = sheets)
    }

    private fun parsePptx(stream: InputStream): DocumentContent.Presentation {
        XMLSlideShow(stream).use { ppt ->
            val slides = ppt.slides.mapIndexed { idx, slide ->
                var slideTitle: String? = slide.title?.trim()?.takeIf { it.isNotEmpty() }
                val lines = ArrayList<String>()
                val tables = ArrayList<DocBlock.Table>()
                val images = ArrayList<android.graphics.Bitmap>()
                var unsupportedCount = 0

                for (shape in slide.shapes) {
                    when (shape) {
                        is XSLFTextShape -> {
                            val raw = shape.text?.trim().orEmpty()
                            if (raw.isNotEmpty()) {
                                if (slideTitle == null) {
                                    slideTitle = raw.lines().first().trim()
                                    raw.lines().drop(1).map { it.trim() }.filter { it.isNotEmpty() }.forEach(lines::add)
                                } else if (raw != slideTitle) {
                                    raw.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach(lines::add)
                                }
                            }
                        }
                        is XSLFTable -> {
                            val tRows = shape.rows.map { r ->
                                r.cells.map { it.text?.trim().orEmpty() }
                            }
                            if (tRows.isNotEmpty()) {
                                tables.add(DocBlock.Table(tRows.first(), tRows.drop(1)))
                            }
                        }
                        is XSLFPictureShape -> {
                            val picBytes = runCatching { shape.pictureData?.data }.getOrNull()
                            if (picBytes != null) {
                                decodeDownsampledBitmap(picBytes, 1080)?.let(images::add)
                            }
                        }
                        else -> unsupportedCount++
                    }
                }

                val bgColor = runCatching {
                    val bg = slide.background ?: return@runCatching null
                    val colorObj = bg.javaClass.getMethod("getFillColor").invoke(bg) ?: return@runCatching null
                    val rgb = colorObj.javaClass.getMethod("getRGB").invoke(colorObj) as? Int
                    rgb
                }.getOrNull()

                val notice = if (slideTitle == null && lines.isEmpty() && tables.isEmpty() && images.isEmpty() && unsupportedCount > 0) {
                    "This slide contains vector graphics or SmartArt that cannot be rendered directly. Use Open with to view in a presentation app."
                } else null

                PresentationSlide(
                    slideNumber = idx + 1,
                    title = slideTitle,
                    bodyLines = lines,
                    tables = tables,
                    images = images,
                    backgroundArgb = bgColor,
                    unsupportedElementsNotice = notice
                )
            }
            return DocumentContent.Presentation(formatLabel = "PPTX", slides = slides)
        }
    }

    private fun parseOdp(stream: InputStream): DocumentContent.Presentation {
        val contentXml = extractZipEntryBytes(stream, "content.xml")
            ?: throw IllegalArgumentException("Invalid ODP presentation (missing content.xml)")
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(contentXml.inputStream(), "UTF-8")

        val slides = ArrayList<PresentationSlide>()
        var inPage = false
        var pageLines = ArrayList<String>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "page" -> {
                        inPage = true
                        pageLines = ArrayList()
                    }
                    "p" -> {
                        if (inPage) {
                            val t = readElementText(parser).trim()
                            if (t.isNotEmpty()) pageLines.add(t)
                        }
                    }
                }
            } else if (event == XmlPullParser.END_TAG && parser.name == "page" && inPage) {
                inPage = false
                slides.add(
                    PresentationSlide(
                        slideNumber = slides.size + 1,
                        title = pageLines.firstOrNull(),
                        bodyLines = pageLines.drop(1),
                        unsupportedElementsNotice = if (pageLines.isEmpty()) {
                            "This slide contains non-text graphics that cannot be rendered directly."
                        } else null
                    )
                )
            }
            event = parser.next()
        }
        return DocumentContent.Presentation(formatLabel = "ODP", slides = slides)
    }

    private fun parseMarkdown(stream: InputStream): DocumentContent.PagedFlowDocument {
        val mdText = stream.bufferedReader(StandardCharsets.UTF_8).readText()
        val extensions = listOf(TablesExtension.create(), TaskListItemsExtension.create())
        val parser = Parser.builder().extensions(extensions).build()
        val root = parser.parse(mdText)
        val blocks = ArrayList<DocBlock>()

        var node: Node? = root.firstChild
        while (node != null) {
            when (node) {
                is org.commonmark.node.Heading -> {
                    blocks.add(DocBlock.Heading(extractInlineText(node), node.level.coerceIn(1, 6)))
                }
                is org.commonmark.node.Paragraph -> {
                    val txt = extractInlineText(node).trim()
                    if (txt.isNotEmpty()) blocks.add(DocBlock.Paragraph(txt))
                }
                is FencedCodeBlock -> {
                    blocks.add(DocBlock.CodeFence(node.literal?.trimEnd('\n').orEmpty(), node.info))
                }
                is IndentedCodeBlock -> {
                    blocks.add(DocBlock.CodeFence(node.literal?.trimEnd('\n').orEmpty()))
                }
                is BlockQuote -> {
                    blocks.add(DocBlock.Quote(extractInlineText(node).trim()))
                }
                is BulletList, is OrderedList -> {
                    collectMarkdownListItems(node, 0, blocks)
                }
                is ThematicBreak -> {
                    blocks.add(DocBlock.HorizontalDivider)
                }
                is TableBlock -> {
                    val headers = ArrayList<String>()
                    val rows = ArrayList<List<String>>()
                    var child = node.firstChild
                    while (child != null) {
                        if (child is TableHead) {
                            var hr = child.firstChild
                            while (hr != null) {
                                if (hr is TableRow) {
                                    var hc = hr.firstChild
                                    while (hc != null) {
                                        if (hc is TableCell) headers.add(extractInlineText(hc).trim())
                                        hc = hc.next
                                    }
                                }
                                hr = hr.next
                            }
                        } else if (child is TableBody) {
                            var br = child.firstChild
                            while (br != null) {
                                if (br is TableRow) {
                                    val r = ArrayList<String>()
                                    var bc = br.firstChild
                                    while (bc != null) {
                                        if (bc is TableCell) r.add(extractInlineText(bc).trim())
                                        bc = bc.next
                                    }
                                    rows.add(r)
                                }
                                br = br.next
                            }
                        }
                        child = child.next
                    }
                    if (headers.isNotEmpty() || rows.isNotEmpty()) {
                        blocks.add(DocBlock.Table(headers, rows))
                    }
                }
            }
            node = node.next
        }
        return DocumentContent.PagedFlowDocument(
            formatLabel = "Markdown",
            blocks = blocks.ifEmpty { listOf(DocBlock.Paragraph("(Empty markdown file)", isItalic = true)) }
        )
    }

    private fun collectMarkdownListItems(listNode: Node, depth: Int, out: MutableList<DocBlock>) {
        var item = listNode.firstChild
        var index = 1
        val ordered = listNode is OrderedList
        while (item != null) {
            if (item is ListItem) {
                var checked: Boolean? = null
                val textBuilder = StringBuilder()
                var sub = item.firstChild
                while (sub != null) {
                    when (sub) {
                        is TaskListItemMarker -> checked = sub.isChecked
                        is BulletList, is OrderedList -> collectMarkdownListItems(sub, depth + 1, out)
                        else -> {
                            val t = extractInlineText(sub).trim()
                            if (t.isNotEmpty()) {
                                if (textBuilder.isNotEmpty()) textBuilder.append(' ')
                                textBuilder.append(t)
                            }
                        }
                    }
                    sub = sub.next
                }
                val label = if (ordered && checked == null) "${index}. $textBuilder" else textBuilder.toString()
                if (label.isNotBlank()) {
                    out.add(DocBlock.BulletItem(label, indentLevel = depth, checkedState = checked))
                }
                index++
            }
            item = item.next
        }
    }

    private fun extractInlineText(node: Node): String {
        val sb = StringBuilder()
        node.accept(object : AbstractVisitor() {
            override fun visit(text: Text) {
                sb.append(text.literal)
            }

            override fun visit(code: Code) {
                sb.append(code.literal)
            }

            override fun visit(softLineBreak: SoftLineBreak) {
                sb.append(' ')
            }

            override fun visit(hardLineBreak: HardLineBreak) {
                sb.append('\n')
            }
        })
        return sb.toString()
    }

    private fun extractZipEntryBytes(stream: InputStream, targetName: String): ByteArray? {
        ZipInputStream(stream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == targetName) {
                    return zis.readBytes()
                }
                entry = zis.nextEntry
            }
        }
        return null
    }

    private fun readElementText(parser: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.TEXT -> sb.append(parser.text)
                XmlPullParser.START_TAG -> {
                    depth++
                    if (parser.name == "s") sb.append(' ')
                    if (parser.name == "tab") sb.append('\t')
                    if (parser.name == "line-break") sb.append('\n')
                }
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return sb.toString()
    }

    private fun decodeDownsampledBitmap(bytes: ByteArray, maxDimension: Int): android.graphics.Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }.getOrNull()
    }
}
