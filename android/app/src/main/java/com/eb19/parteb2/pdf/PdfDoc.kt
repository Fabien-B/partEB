package com.eb19.parteb2.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * One PDF open for display. Pages are rendered once, at the size they are shown (rotation included), and kept
 * in a small cache, so turning back and forth costs nothing. PdfRenderer is not thread-safe: one thread per file.
 */
class PdfDoc(file: File) : Closeable {
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(pfd)
    private val executor = Executors.newSingleThreadExecutor()
    private val thread = executor.asCoroutineDispatcher()
    val pageCount: Int = renderer.pageCount

    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    data class Request(val page: Int, val width: Int, val height: Int, val rotation: Int, val scale: Float, val highContrast: Boolean) {
        val key get() = "$page/$width/$height/$rotation/$scale/$highContrast"
    }

    suspend fun render(r: Request): Bitmap = cache.get(r.key) ?: withContext(thread) {
        cache.get(r.key) ?: draw(r).also { cache.put(r.key, it) }
    }

    private fun draw(r: Request): Bitmap {
        renderer.openPage(r.page).use { page ->
            val quarter = ((r.rotation % 4) + 4) % 4
            val pw = page.width.toFloat()
            val ph = page.height.toFloat()
            val (rw, rh) = if (quarter % 2 == 1) ph to pw else pw to ph
            val fit = min(r.width / rw, r.height / rh) * r.scale
            val bw = (rw * fit).roundToInt().coerceAtLeast(1)
            val bh = (rh * fit).roundToInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            val m = Matrix()
            m.postScale(fit, fit)
            m.postRotate(90f * quarter)
            when (quarter) {
                1 -> m.postTranslate(bw.toFloat(), 0f)
                2 -> m.postTranslate(bw.toFloat(), bh.toFloat())
                3 -> m.postTranslate(0f, bh.toFloat())
            }
            page.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            if (r.highContrast) threshold(bmp)
            return bmp
        }
    }

    /** Pure black and white: sharper on e-ink, and greys from scans disappear. */
    private fun threshold(bmp: Bitmap) {
        val w = bmp.width
        val row = IntArray(w)
        for (y in 0 until bmp.height) {
            bmp.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val c = row[x]
                val lum = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                row[x] = if (lum < 170) Color.BLACK else Color.WHITE
            }
            bmp.setPixels(row, 0, w, 0, y, w, 1)
        }
    }

    override fun close() {
        executor.execute {
            runCatching { renderer.close() }
            runCatching { pfd.close() }
        }
        executor.shutdown()
        cache.evictAll()
    }

    companion object {
        const val CACHE_BYTES = 48 * 1024 * 1024
    }
}
