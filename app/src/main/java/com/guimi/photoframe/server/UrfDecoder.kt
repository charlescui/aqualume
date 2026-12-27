package com.guimi.photoframe.server

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import kotlin.math.ceil

/**
 * Decodes Apple UNIRAST (image/urf) multi-page print raster files into Bitmaps,
 * and trims solid white print margins for borderless display.
 */
object UrfDecoder {
    private const val TAG = "UrfDecoder"
    private const val MAX_OUTPUT_DIM = 2800

    fun decodePages(urfFile: File, onPage: (pageIndex: Int, bitmap: Bitmap) -> Unit): Int {
        var decoded = 0
        DataInputStream(BufferedInputStream(FileInputStream(urfFile), 65536)).use { dis ->
            val magic = ByteArray(8)
            dis.readFully(magic)
            val magicStr = String(magic, 0, 7, Charsets.US_ASCII)
            if (magicStr != "UNIRAST") {
                Log.w(TAG, "Invalid URF magic: $magicStr")
                return 0
            }
            val pageCount = dis.readInt().coerceIn(0, 200)
            Log.i(TAG, "Decoding URF with $pageCount page(s)")

            for (pageIdx in 0 until pageCount) {
                val bpp = dis.readUnsignedByte()
                val colorSpace = dis.readUnsignedByte()
                dis.skipBytes(10) // duplex, quality, unknown/media
                val width = dis.readInt()
                val height = dis.readInt()
                val dpi = dis.readInt()
                dis.skipBytes(8) // reserved

                Log.i(TAG, "URF page $pageIdx: ${width}x$height bpp=$bpp cs=$colorSpace dpi=$dpi")
                if (width <= 0 || height <= 0 || width > 20000 || height > 20000) break

                val bytesPerPixel = (bpp / 8).coerceAtLeast(1)
                val maxDim = maxOf(width, height)
                val step = if (maxDim > MAX_OUTPUT_DIM) ceil(maxDim.toDouble() / MAX_OUTPUT_DIM).toInt() else 1
                val outW = ((width + step - 1) / step).coerceAtLeast(1)
                val outH = ((height + step - 1) / step).coerceAtLeast(1)
                val pixels = IntArray(outW * outH) { Color.WHITE }

                val lineColors = IntArray(width)
                val pxBuf = ByteArray(bytesPerPixel)
                var y = 0
                try {
                    while (y < height) {
                        val lineRepeat = dis.readUnsignedByte() + 1
                        var x = 0
                        while (x < width) {
                            val codeByte = dis.readByte().toInt()
                            when {
                                codeByte == -128 -> {
                                    // Fill remainder of line with white
                                    lineColors.fill(Color.WHITE, x, width)
                                    x = width
                                }
                                codeByte >= 0 -> {
                                    // Repeat single pixel (codeByte + 1) times
                                    val count = minOf(codeByte + 1, width - x)
                                    dis.readFully(pxBuf)
                                    val argb = pixelToArgb(pxBuf, bpp, colorSpace)
                                    lineColors.fill(argb, x, x + count)
                                    x += count
                                }
                                else -> {
                                    // Copy (-codeByte + 1) verbatim pixels
                                    val count = (-codeByte) + 1
                                    for (i in 0 until count) {
                                        dis.readFully(pxBuf)
                                        if (x < width) {
                                            lineColors[x] = pixelToArgb(pxBuf, bpp, colorSpace)
                                            x++
                                        }
                                    }
                                }
                            }
                        }
                        val endY = minOf(y + lineRepeat, height)
                        for (row in y until endY) {
                            if (row % step == 0) {
                                val outRow = row / step
                                if (outRow < outH) {
                                    val dstOff = outRow * outW
                                    var ox = 0
                                    var sx = 0
                                    while (ox < outW && sx < width) {
                                        pixels[dstOff + ox] = lineColors[sx]
                                        ox++
                                        sx += step
                                    }
                                }
                            }
                        }
                        y = endY
                    }
                } catch (_: EOFException) {
                    Log.w(TAG, "URF page $pageIdx reached EOF at row $y/$height")
                }

                val rawBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                rawBmp.setPixels(pixels, 0, outW, 0, 0, outW, outH)
                val trimmed = trimWhiteMargins(rawBmp)
                if (trimmed !== rawBmp) rawBmp.recycle()
                onPage(pageIdx, trimmed)
                trimmed.recycle()
                decoded++
            }
        }
        return decoded
    }

    private fun pixelToArgb(buf: ByteArray, bpp: Int, colorSpace: Int): Int {
        return when (bpp) {
            8 -> {
                val g = buf[0].toInt() and 0xFF
                Color.rgb(g, g, g)
            }
            24 -> {
                val r = buf[0].toInt() and 0xFF
                val g = buf[1].toInt() and 0xFF
                val b = buf[2].toInt() and 0xFF
                Color.rgb(r, g, b)
            }
            32 -> {
                if (colorSpace == 6) { // CMYK
                    val c = (buf[0].toInt() and 0xFF) / 255f
                    val m = (buf[1].toInt() and 0xFF) / 255f
                    val y = (buf[2].toInt() and 0xFF) / 255f
                    val k = (buf[3].toInt() and 0xFF) / 255f
                    val r = ((1f - c) * (1f - k) * 255f).toInt().coerceIn(0, 255)
                    val g = ((1f - m) * (1f - k) * 255f).toInt().coerceIn(0, 255)
                    val b = ((1f - y) * (1f - k) * 255f).toInt().coerceIn(0, 255)
                    Color.rgb(r, g, b)
                } else {
                    val r = buf[0].toInt() and 0xFF
                    val g = buf[1].toInt() and 0xFF
                    val b = buf[2].toInt() and 0xFF
                    Color.rgb(r, g, b)
                }
            }
            else -> Color.WHITE
        }
    }

    /**
     * Automatically trims near-white printer margins while preserving legitimate bright photos.
     */
    fun trimWhiteMargins(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 64 || h < 64) return src

        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        fun isWhite(c: Int): Boolean {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            return r >= 246 && g >= 246 && b >= 246
        }

        fun isRowWhite(y: Int): Boolean {
            var nonWhite = 0
            val maxNonWhite = (w * 0.01f).toInt().coerceAtLeast(2)
            val off = y * w
            var x = 0
            while (x < w) {
                if (!isWhite(pixels[off + x])) {
                    nonWhite++
                    if (nonWhite > maxNonWhite) return false
                }
                x += 2
            }
            return true
        }

        fun isColWhite(x: Int, top: Int, bottom: Int): Boolean {
            var nonWhite = 0
            val maxNonWhite = ((bottom - top) * 0.01f).toInt().coerceAtLeast(2)
            var y = top
            while (y <= bottom) {
                if (!isWhite(pixels[y * w + x])) {
                    nonWhite++
                    if (nonWhite > maxNonWhite) return false
                }
                y += 2
            }
            return true
        }

        var top = 0
        while (top < h / 2 && isRowWhite(top)) top++
        var bottom = h - 1
        while (bottom > top + h / 5 && isRowWhite(bottom)) bottom--
        var left = 0
        while (left < w / 2 && isColWhite(left, top, bottom)) left++
        var right = w - 1
        while (right > left + w / 5 && isColWhite(right, top, bottom)) right--

        val cropW = right - left + 1
        val cropH = bottom - top + 1
        val trimmedEnough = (w - cropW > w * 0.015f) || (h - cropH > h * 0.015f)
        val validResult = cropW >= w * 0.25f && cropH >= h * 0.25f
        return if (trimmedEnough && validResult) {
            Bitmap.createBitmap(src, left, top, cropW, cropH)
        } else {
            src
        }
    }
}
