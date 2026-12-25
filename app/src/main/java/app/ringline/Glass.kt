package app.ringline

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.view.View
import android.widget.FrameLayout

/**
 * A frame whose child 0 is the content. Every [GlassPanel] child is drawn over a
 * blurred copy of that content. The content is recorded once per frame into a
 * RenderNode and replayed under each panel. Panels redraw only when the frame does,
 * so an idle screen draws nothing.
 */
open class GlassFrame(c: Context) : FrameLayout(c) {
    private val node = RenderNode("glass-src")

    override fun dispatchDraw(canvas: Canvas) {
        val content = if (childCount > 0) getChildAt(0) else null
        if (content == null || !canvas.isHardwareAccelerated || !T.glassOn || width == 0) {
            super.dispatchDraw(canvas); return
        }
        node.setPosition(0, 0, width, height)
        val rc = node.beginRecording()
        if (content.visibility == VISIBLE) drawChild(rc, content, drawingTime)
        node.endRecording()
        canvas.drawRenderNode(node)
        val t = drawingTime
        for (i in 1 until childCount) {
            val ch = getChildAt(i)
            if (ch.visibility != VISIBLE) continue
            if (ch is GlassPanel) ch.drawBackdrop(canvas, node)
            drawChild(canvas, ch, t)
        }
    }
}

/**
 * A floating panel with a frosted backdrop. Its parent must be a [GlassFrame].
 * [radius] < 0 means fully round (capsule).
 */
open class GlassPanel(c: Context) : FrameLayout(c) {
    var radius = -1f
    var tint = 0; var useThemeTint = true
    var rim = true
    var castShadow = true
    var backdropAlpha = 1f
        set(v) { field = v; (parent as? View)?.invalidate() }

    private val pn = RenderNode("glass-panel")
    private var effectFor = -1f
    private val path = Path()
    private val rect = RectF()
    private val tintP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowP = Paint(Paint.ANTI_ALIAS_FLAG)

    init { setWillNotDraw(true) }

    private fun effect(): RenderEffect {
        val blur = RenderEffect.createBlurEffect(T.dp(18), T.dp(18), Shader.TileMode.CLAMP)
        val cm = ColorMatrix().apply { setSaturation(1.7f) }
        if (T.dark) {
            // Darken a little so text on top stays readable.
            val d = ColorMatrix(floatArrayOf(0.85f, 0f, 0f, 0f, 0f, 0f, 0.85f, 0f, 0f, 0f, 0f, 0f, 0.85f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
            cm.postConcat(d)
        }
        return RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(cm), blur)
    }

    fun cornerRadius(): Float = if (radius < 0) height / 2f else radius

    fun drawBackdrop(canvas: Canvas, src: RenderNode) {
        val w = width; val h = height
        if (w == 0 || h == 0) return
        val a = alpha * backdropAlpha
        if (a <= 0.01f) return
        val x = left + translationX; val y = top + translationY
        if (effectFor != T.density + (if (T.dark) 1000f else 0f)) {
            pn.setRenderEffect(effect()); effectFor = T.density + (if (T.dark) 1000f else 0f)
        }
        pn.setPosition(0, 0, w, h)
        pn.alpha = a
        val rc = pn.beginRecording()
        rc.translate(-x, -y)
        rc.drawRenderNode(src)
        pn.endRecording()

        val rr = cornerRadius()
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(scaleX, scaleY, pivotX, pivotY)
        if (castShadow) {
            val sa = ((T.shadow ushr 24) * a).toInt()
            shadowP.setShadowLayer(T.dp(14), 0f, T.dp(4), (T.shadow and 0xFFFFFF) or (sa shl 24))
            shadowP.color = (T.glassTint and 0x00FFFFFF) or (((T.glassTint ushr 24) * a).toInt() shl 24)
            canvas.drawRoundRect(rect, rr, rr, shadowP)
        }
        path.reset(); path.addRoundRect(rect, rr, rr, Path.Direction.CW)
        canvas.clipPath(path)
        canvas.drawRenderNode(pn)
        val tc = if (useThemeTint) T.glassTint else tint
        tintP.color = tc
        tintP.alpha = ((tc ushr 24) * a).toInt()
        canvas.drawRect(rect, tintP)
        if (rim) {
            rimP.strokeWidth = T.dp(1f)
            rimP.color = T.glassRim
            rimP.alpha = ((T.glassRim ushr 24) * a).toInt()
            rect.inset(T.dp(0.5f), T.dp(0.5f))
            canvas.drawRoundRect(rect, rr, rr, rimP)
        }
        canvas.restore()
    }

    /** Fallback without blur: called from draw when glass is off. */
    override fun draw(canvas: Canvas) {
        if (!T.glassOn || !canvas.isHardwareAccelerated) {
            val rr = cornerRadius()
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            tintP.color = if (T.dark) 0xF21C1C1E.toInt() else 0xF2F9F9F9.toInt()
            tintP.alpha = (tintP.alpha * backdropAlpha).toInt()
            canvas.drawRoundRect(rect, rr, rr, tintP)
        }
        super.draw(canvas)
    }
}
