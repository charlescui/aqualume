package com.guimi.photoframe.server

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File

/**
 * Renders each page of an AirPrint PDF job at high resolution and trims white margins.
 */
object PdfPageExtractor {
    private const val TAG = "PdfPageExtractor"
    private const val TARGET_MAX_SIDE = 2400

    fun extractPages(pdfFile: File, onPage: (pageIndex: Int, bitmap: Bitmap) -> Unit): Int {
        var count = 0
        try {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val pages = renderer.pageCount.coerceAtMost(100)
                    Log.i(TAG, "Rendering AirPrint PDF with $pages page(s)")
                    for (i in 0 until pages) {
                        renderer.openPage(i).use { page ->
                            val maxPt = maxOf(page.width, page.height).coerceAtLeast(1)
                            val scale = (TARGET_MAX_SIDE.toFloat() / maxPt).coerceIn(1f, 4.5f)
                            val bmpW = (page.width * scale).toInt().coerceAtLeast(1)
                            val bmpH = (page.height * scale).toInt().coerceAtLeast(1)

                            val raw = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            val canvas = Canvas(raw)
                            canvas.drawColor(Color.WHITE)
                            page.render(raw, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                            val trimmed = UrfDecoder.trimWhiteMargins(raw)
                            if (trimmed !== raw) raw.recycle()
                            onPage(i, trimmed)
                            trimmed.recycle()
                            count++
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed extracting PDF pages", e)
        }
        return count
    }
}
