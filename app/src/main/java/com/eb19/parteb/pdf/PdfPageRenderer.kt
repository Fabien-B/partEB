package com.eb19.parteb.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File

class PdfPageRenderer(file: File) : Closeable {
    private val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(descriptor)
    private val lock = Any()
    private var closed = false
    private val cache = object : LinkedHashMap<Int, Bitmap>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Bitmap>?): Boolean {
            val remove = size > 3
            if (remove) eldest?.value?.recycle()
            return remove
        }
    }

    val pageCount: Int = renderer.pageCount

    suspend fun render(pageIndex: Int, targetWidth: Int): Bitmap = withContext(Dispatchers.IO) {
        synchronized(lock) {
            check(!closed) { "PDF renderer is closed" }
            val clamped = pageIndex.coerceIn(0, pageCount - 1)
            cache[clamped]?.let { return@withContext it }
            renderer.openPage(clamped).use { page ->
                val scale = targetWidth.toFloat() / page.width.toFloat()
                val width = targetWidth.coerceAtLeast(1)
                val height = (page.height * scale).toInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                cache[clamped] = bitmap
                bitmap
            }
        }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            cache.values.forEach { it.recycle() }
            cache.clear()
            renderer.close()
            descriptor.close()
        }
    }
}
