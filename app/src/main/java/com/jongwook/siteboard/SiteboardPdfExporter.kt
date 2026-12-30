package com.jongwook.siteboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

object SiteboardPdfExporter {
    private val exporting = AtomicBoolean()
    private const val WIDTH = 595
    private const val HEIGHT = 842
    private const val MARGIN = 32f
    private const val GRID_TOP = 126f
    private const val GRID_BOTTOM = 784f
    private const val GAP = 12f
    private const val CARD_PADDING = 10f
    private const val METADATA_HEIGHT = 114f

    fun exportProjectPdf(context: Context, siteTitle: String, posts: List<PostEntity>, photosPerPage: Int = 2): Uri {
        require(posts.isNotEmpty()) { "내보낼 기록이 없습니다." }
        require(photosPerPage == 2 || photosPerPage == 4)
        check(exporting.compareAndSet(false, true)) { "PDF 보고서를 생성하고 있습니다." }
        val document = PdfDocument()
        try {
            val sheet = PhotoSheet(document, siteTitle, posts.size)
            val columns = photosPerPage / 2
            val cardWidth = (WIDTH - MARGIN * 2 - GAP * (columns - 1)) / columns
            val cardHeight = (GRID_BOTTOM - GRID_TOP - GAP) / 2
            val fields = FieldDefManager.activeFields(context).filterNot { it.id == FieldDefManager.ID_TITLE }
            val gpsEnabled = context.getSharedPreferences("SiteboardPrefs", Context.MODE_PRIVATE)
                .getBoolean("gps_enabled", false)
            val longMetadata = mutableListOf<String>()
            posts.chunked(photosPerPage).forEachIndexed { sheetIndex, pagePosts ->
                sheet.page("공사 사진대지") { canvas ->
                    pagePosts.forEachIndexed { index, post ->
                        val left = MARGIN + (index % columns) * (cardWidth + GAP)
                        val top = GRID_TOP + (index / columns) * (cardHeight + GAP)
                        val bounds = RectF(left, top, left + cardWidth, top + cardHeight)
                        val number = sheetIndex * photosPerPage + index + 1
                        val values = FieldDefManager.recordValues(post)
                        val metadata = buildList {
                            add("등록일  ${post.date}")
                            fields.forEach { field ->
                                values[field.id]?.takeIf { it.isNotBlank() }?.let { add("${field.label}  $it") }
                            }
                            if (gpsEnabled) RecordLocation.addressOrNull(post.location)?.let { add("GPS 위치  $it") }
                        }.joinToString("\n")
                        val cardTitle = "사진 $number   ·   ${post.title}"
                        if (sheet.card(context, canvas, bounds, post, cardTitle, metadata)) {
                            longMetadata.add("$cardTitle\n$metadata")
                        }
                    }
                }
            }
            longMetadata.forEach(sheet::details)
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(Date())
            return DownloadsExport.write(context, "Siteboard_${siteTitle.take(48)}_$stamp.pdf", "application/pdf", document::writeTo)
        } finally {
            document.close()
            exporting.set(false)
        }
    }

    private class PhotoSheet(private val document: PdfDocument, private val site: String, private val count: Int) {
        private val navy = Color.rgb(28, 43, 70)
        private val muted = Color.rgb(77, 91, 114)
        private val line = Color.rgb(204, 213, 225)
        private val panel = Color.rgb(244, 247, 251)
        private val shape = Paint(Paint.ANTI_ALIAS_FLAG)
        private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val title = textPaint(26f, navy, true)
        private val label = textPaint(12f, navy, true)
        private val caption = textPaint(11f, muted)
        private val detail = textPaint(13f, navy)
        private var pageNumber = 0

        fun page(heading: String, body: (Canvas) -> Unit) {
            val page = document.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, ++pageNumber).create())
            try {
                val canvas = page.canvas
                shape.color = navy
                canvas.drawRect(MARGIN, MARGIN, WIDTH - MARGIN, MARGIN + 3f, shape)
                canvas.drawText(heading, MARGIN, 66f, title)
                text(canvas, layout(site, label, (WIDTH - 2 * MARGIN).toInt(), 1), MARGIN, 79f)
                canvas.drawText("전체 ${count}장", MARGIN, 110f, caption)
                shape.color = line
                canvas.drawLine(MARGIN, 799f, WIDTH - MARGIN, 799f, shape)
                canvas.drawText("SITEBOARD", MARGIN, 815f, caption)
                val pageLabel = "$pageNumber"
                canvas.drawText(pageLabel, WIDTH - MARGIN - caption.measureText(pageLabel), 815f, caption)
                body(canvas)
            } finally {
                document.finishPage(page)
            }
        }

        fun card(context: Context, canvas: Canvas, box: RectF, record: PostEntity, heading: String, metadata: String): Boolean {
            shape.color = line
            canvas.drawRect(box, shape)
            shape.color = Color.WHITE
            canvas.drawRect(box.left + 1, box.top + 1, box.right - 1, box.bottom - 1, shape)
            val image = RectF(box.left + CARD_PADDING, box.top + CARD_PADDING, box.right - CARD_PADDING,
                box.bottom - METADATA_HEIGHT)
            shape.color = panel
            canvas.drawRect(image, shape)
            val bitmap = runCatching { PhotoThumbnails.decode(context, record.imageUri) }.getOrNull()
            if (bitmap == null) {
                text(canvas, layout("사진을 불러올 수 없습니다", caption, image.width().toInt(), 1),
                    image.left + CARD_PADDING, image.centerY())
            } else try {
                val scale = minOf(image.width() / bitmap.width, image.height() / bitmap.height)
                val halfWidth = bitmap.width * scale / 2
                val halfHeight = bitmap.height * scale / 2
                canvas.drawBitmap(bitmap, null, RectF(image.centerX() - halfWidth, image.centerY() - halfHeight,
                    image.centerX() + halfWidth, image.centerY() + halfHeight), imagePaint)
            } finally {
                bitmap.recycle()
            }

            val width = image.width().toInt()
            text(canvas, layout(heading, label, width, 1), image.left, image.bottom + 8)
            val full = layout(metadata, caption, width)
            val overflow = full.lineCount > 5
            text(canvas, layout(metadata, caption, width, 5), image.left, image.bottom + 27)
            if (overflow) canvas.drawText("전체 내용은 문서 뒤의 기록 상세에 있습니다.", image.left, box.bottom - 8, caption)
            return overflow
        }

        fun details(content: String) {
            val full = layout(content, detail, (WIDTH - 2 * MARGIN).toInt())
            var first = 0
            while (first < full.lineCount) {
                val startY = full.getLineTop(first)
                var end = first + 1
                while (end < full.lineCount && full.getLineBottom(end) - startY <= GRID_BOTTOM - GRID_TOP) end++
                page("기록 상세") { canvas ->
                    canvas.save()
                    canvas.clipRect(MARGIN, GRID_TOP, WIDTH - MARGIN,
                        GRID_TOP + full.getLineBottom(end - 1) - startY)
                    text(canvas, full, MARGIN, GRID_TOP - startY)
                    canvas.restore()
                }
                first = end
            }
        }

        private fun layout(value: String, paint: TextPaint, width: Int, lines: Int? = null): StaticLayout =
            StaticLayout.Builder.obtain(value, 0, value.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .apply {
                    if (lines != null) setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END)
                }.build()

        private fun text(canvas: Canvas, content: StaticLayout, x: Float, y: Float) {
            canvas.save()
            canvas.translate(x, y)
            content.draw(canvas)
            canvas.restore()
        }

        private fun textPaint(size: Float, ink: Int, bold: Boolean = false) =
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ink
                textSize = size
                typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
    }
}
