package app.ringline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.util.LruCache
import android.view.View
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Contact photos as round bitmaps, and the grey initials circle when there is none. */
object Avatars {
    private val cache = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val loading = HashSet<String>()
    private val failed = HashSet<String>()
    private val waiting = ArrayList<View>()
    private val exec = ThreadPoolExecutor(2, 2, 2, TimeUnit.SECONDS, LinkedBlockingDeque()) { r ->
        Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND + 1); r.run() }, "photo")
    }.apply { allowCoreThreadTimeOut(true) }
    private var app: Context? = null

    private val bmpP = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val gradP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val initP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); typeface = T.medium }
    private val m = Matrix()
    private val r = RectF()
    private var gradDark: Boolean? = null
    private var grad: LinearGradient? = null

    fun init(c: Context) { app = c.applicationContext }

    private fun gradient(): LinearGradient {
        if (gradDark != T.dark || grad == null) {
            gradDark = T.dark
            grad = if (T.dark) LinearGradient(0f, 0f, 0f, 1f, 0xFF8E8E93.toInt(), 0xFF636366.toInt(), Shader.TileMode.CLAMP)
            else LinearGradient(0f, 0f, 0f, 1f, 0xFFA6ABB8.toInt(), 0xFF858994.toInt(), Shader.TileMode.CLAMP)
        }
        return grad!!
    }

    fun initials(given: String, family: String, name: String): String {
        val a = given.firstOrNull { it.isLetterOrDigit() }; val b = family.firstOrNull { it.isLetterOrDigit() }
        if (a != null || b != null) return buildString { if (a != null) append(a.uppercaseChar()); if (b != null) append(b.uppercaseChar()) }
        val parts = name.trim().split(' ').filter { it.isNotEmpty() && it[0].isLetter() }
        return when {
            parts.isEmpty() -> ""
            parts.size == 1 -> parts[0].take(1).uppercase()
            else -> (parts[0].take(1) + parts.last().take(1)).uppercase()
        }
    }

    /** Draw a round avatar. [photo] is a content uri or null. [owner] is redrawn once the photo is ready. */
    fun draw(c: Canvas, cx: Float, cy: Float, radius: Float, photo: String?, initials: String, owner: View?) {
        r.set(cx - radius, cy - radius, cx + radius, cy + radius)
        if (photo != null) {
            val b = cache.get(photo)
            if (b != null) { c.drawBitmap(b, null, r, bmpP); return }
            if (owner != null) request(photo, owner)
        }
        val g = gradient()
        m.setScale(1f, radius * 2); m.postTranslate(0f, cy - radius); g.setLocalMatrix(m)
        gradP.shader = g
        c.drawCircle(cx, cy, radius, gradP)
        if (initials.isNotEmpty()) {
            initP.textSize = radius * (if (initials.length > 1) 0.86f else 0.95f)
            val w = initP.measureText(initials)
            c.drawText(initials, cx - w / 2f, cy - (initP.ascent() + initP.descent()) / 2f, initP)
        } else {
            Icons.draw(c, Icons.PERSON, cx, cy + radius * 0.12f, radius * 1.15f, 0xFFFFFFFF.toInt())
        }
    }

    private fun request(uri: String, owner: View) {
        if (uri in failed) return
        if (!waiting.contains(owner)) waiting.add(owner)
        if (!loading.add(uri)) return
        val ctx = app ?: return
        val size = T.dpi(120)
        exec.execute {
            var out: Bitmap? = null
            try {
                val src = ImageDecoder.createSource(ctx.contentResolver, Uri.parse(uri))
                val raw = ImageDecoder.decodeBitmap(src) { d, info, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val s = minOf(info.size.width, info.size.height)
                    if (s > size) d.setTargetSampleSize(maxOf(1, s / size))
                }
                val s = minOf(raw.width, raw.height)
                val round = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
                val cv = Canvas(round)
                val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                p.shader = BitmapShader(raw, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(Matrix().apply { setTranslate(-(raw.width - s) / 2f, -(raw.height - s) / 2f) })
                }
                cv.drawCircle(s / 2f, s / 2f, s / 2f, p)
                out = round.copy(Bitmap.Config.HARDWARE, false) ?: round
                if (out !== round) round.recycle()
            } catch (_: Exception) {}
            Bg.ui {
                loading.remove(uri)
                if (out != null) cache.put(uri, out) else failed.add(uri)
                val ws = ArrayList(waiting); waiting.clear()
                for (v in ws) v.invalidate()
            }
        }
    }

    fun get(uri: String?): Bitmap? = uri?.let { cache.get(it) }
    fun trim() { cache.evictAll(); failed.clear() }
}
