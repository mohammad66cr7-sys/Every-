package ir.hamkharj.app

import android.content.Context
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint

object PdfReportWriter {
    fun write(context: Context, uri: Uri, paragraphs: List<String>) {
        val document = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 42f
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11f
            color = android.graphics.Color.BLACK
        }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 20f
            color = android.graphics.Color.rgb(150, 112, 35)
            isFakeBoldText = true
        }
        var pageNumber = 0
        var page: PdfDocument.Page? = null
        var canvas: android.graphics.Canvas? = null
        var y = margin

        fun startPage() {
            pageNumber++
            page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            canvas = page!!.canvas
            y = margin
            canvas!!.drawText("HAMKHARJ | هم‌خرج", pageWidth - margin, y + 18f, titlePaint.apply { textAlign = Paint.Align.RIGHT })
            titlePaint.textAlign = Paint.Align.LEFT
            y += 42f
        }

        fun finishPage() {
            page?.let { document.finishPage(it) }
            page = null
            canvas = null
        }

        try {
            startPage()
            paragraphs.forEachIndexed { index, paragraph ->
                val currentPaint = if (index == 0) titlePaint else paint
                val layout = StaticLayout.Builder
                    .obtain(paragraph, 0, paragraph.length, currentPaint, (pageWidth - margin * 2).toInt())
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setTextDirection(android.text.TextDirectionHeuristics.RTL)
                    .setIncludePad(true)
                    .build()
                val needed = layout.height + 14f
                if (y + needed > pageHeight - margin) {
                    finishPage()
                    startPage()
                }
                canvas!!.save()
                canvas!!.translate(margin, y)
                layout.draw(canvas)
                canvas!!.restore()
                y += needed
            }
            finishPage()
            context.contentResolver.openOutputStream(uri)?.use { output ->
                document.writeTo(output)
            } ?: error("امکان نوشتن فایل وجود ندارد.")
        } finally {
            document.close()
        }
    }
}
