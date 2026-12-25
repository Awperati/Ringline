package app.ringline

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import kotlin.math.max
import kotlin.math.min

/** System bar sizes, kept current by MainActivity. */
object Ins {
    var top = 0; var bottom = 0; var ime = 0
    /** Top of the floating tab bar, from the bottom of the screen. */
    fun tabBarSpace(): Float = T.dp(62) + gap() + T.dp(8)
    fun gap(): Float = max(bottom.toFloat() - T.dp(6), T.dp(10))
}

val EASE = PathInterpolator(0.25f, 0.1f, 0.25f, 1f)
val EASE_OUT = DecelerateInterpolator(1.8f)

/** A full-screen page pushed on the stack. */
abstract class Screen(c: Context) : GlassFrame(c) {
    open fun onBack(): Boolean = false
    open fun shown() {}
    open fun gone() {}
    open fun insetsChanged() { requestLayout(); invalidate() }
    init { setBackgroundColor(T.groupedBg); isClickable = true }
}

/** A round or capsule glass button with an icon or a word. */
class GlassButton(c: Context, var icon: Int = -1, var text: String? = null) : GlassPanel(c) {
    var color = T.label
    var on = false
    var onTap: (() -> Unit)? = null
    private val tp = T.text(17f, T.medium)
    private val hp = T.fillPaint(0)
    private var pressed = false
    private val rr = RectF()

    init { setWillNotDraw(false); isClickable = true; contentDescription = text }

    fun preferredWidth(): Int {
        val t = text ?: return T.dpi(44)
        tp.color = color
        return (tp.measureText(t) + T.dp(32)).toInt()
    }

    override fun onDraw(canvas: Canvas) {
        rr.set(0f, 0f, width.toFloat(), height.toFloat())
        val r = cornerRadius()
        if (on) { hp.color = T.blue; canvas.drawRoundRect(rr, r, r, hp) }
        if (pressed) { hp.color = if (T.dark) 0x33FFFFFF else 0x1A000000; canvas.drawRoundRect(rr, r, r, hp) }
        val fg = if (on) 0xFFFFFFFF.toInt() else color
        if (icon >= 0) Icons.draw(canvas, icon, width / 2f, height / 2f, T.dp(20), fg)
        text?.let {
            tp.color = fg
            val w = tp.measureText(it)
            canvas.drawText(it, (width - w) / 2f, height / 2f - (tp.ascent() + tp.descent()) / 2f, tp)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = true; animate().scaleX(1.08f).scaleY(1.08f).setDuration(120).start(); invalidate() }
            MotionEvent.ACTION_UP -> {
                val inside = e.x >= 0 && e.y >= 0 && e.x <= width && e.y <= height
                pressed = false; animate().scaleX(1f).scaleY(1f).setDuration(200).start(); invalidate()
                if (inside) { performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); onTap?.invoke() }
            }
            MotionEvent.ACTION_CANCEL -> { pressed = false; animate().scaleX(1f).scaleY(1f).setDuration(200).start(); invalidate() }
        }
        return true
    }

    override fun setScaleX(scaleX: Float) { super.setScaleX(scaleX); (parent as? View)?.invalidate() }
}

/** One entry of a menu or sheet. */
class MenuItem(
    val title: String,
    val icon: Int = -1,
    val checked: Boolean = false,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val separatorBefore: Boolean = false,
    val action: () -> Unit = {},
)

/** The top-level frame of MainActivity and CallActivity. Child 0 is the stack. Popups go above it. */
class RootFrame(c: Context) : GlassFrame(c) {
    var popup: Popup? = null

    fun closePopup(): Boolean {
        val p = popup ?: return false
        p.dismiss(); return true
    }

    fun show(p: Popup) {
        popup?.dismiss(immediate = true)
        popup = p
        addView(p.scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(p.panel, LayoutParams(p.w, p.h))
        p.panel.x = p.px; p.panel.y = p.py
        p.animateIn()
    }

    /** Width that works even when this view has not been measured yet (handoff 7.11). */
    fun usableWidth(): Int = if (width > 0) width else resources.displayMetrics.widthPixels
    fun usableHeight(): Int = if (height > 0) height else resources.displayMetrics.heightPixels
}

/** A menu that grows from an anchor point, or a centred alert. Drawn inside the window. */
class Popup private constructor(val root: RootFrame, val items: List<MenuItem>, val title: String?, val message: String?, val alert: Boolean) {
    lateinit var panel: GlassPanel
    lateinit var scrim: View
    var w = 0; var h = 0; var px = 0f; var py = 0f
    private var originX = 0f; private var originY = 0f
    private var dismissing = false

    private val titleP = T.text(13f, T.semibold, T.label2)
    private val alertTitleP = T.text(17f, T.semibold, T.label)
    private val msgP = T.text(13f, T.regular, T.label)
    private val itemP = T.text(17f, T.regular, T.label)
    private val sepP = T.fillPaint(T.sep)
    private val hiP = T.fillPaint(if (T.dark) 0x26FFFFFF else 0x14000000)
    private val rowH = T.dp(46)
    private val titleLines = ArrayList<String>()
    private val msgLines = ArrayList<String>()
    private var headH = 0f

    companion object {
        fun menu(root: RootFrame, anchor: View?, ax: Float, ay: Float, items: List<MenuItem>, title: String? = null): Popup {
            val p = Popup(root, items, title, null, false)
            p.build(anchor, ax, ay); root.show(p); return p
        }
        fun alert(root: RootFrame, title: String, message: String?, items: List<MenuItem>): Popup {
            val p = Popup(root, items, title, message, true)
            p.build(null, 0f, 0f); root.show(p); return p
        }
    }

    private fun wrap(p: Paint, s: String, maxW: Float, out: ArrayList<String>) {
        for (para in s.split('\n')) {
            var line = ""
            for (word in para.split(' ')) {
                val t = if (line.isEmpty()) word else "$line $word"
                if (p.measureText(t) <= maxW || line.isEmpty()) line = t else { out.add(line); line = word }
            }
            out.add(line)
        }
    }

    private fun build(anchor: View?, ax: Float, ay: Float) {
        val c = root.context
        val sw = root.usableWidth(); val sh = root.usableHeight()
        w = if (alert) min(T.dpi(290), sw - T.dpi(48)) else min(T.dpi(250), sw - T.dpi(32))
        if (w <= 0) w = T.dpi(250)
        val inner = w - T.dp(32)
        if (alert) {
            wrap(alertTitleP, title ?: "", inner, titleLines)
            message?.let { wrap(msgP, it, inner, msgLines) }
            headH = T.dp(20) + titleLines.size * T.sp(22f) + msgLines.size * T.sp(18f) + T.dp(18)
        } else if (title != null) {
            wrap(titleP, title, inner, titleLines)
            headH = T.dp(12) + titleLines.size * T.sp(18f) + T.dp(8)
        }
        val itemsH = if (alert && items.size == 2) rowH else items.size * rowH
        h = min((headH + itemsH).toInt(), sh - Ins.top - Ins.bottom - T.dpi(40))

        if (alert) {
            px = (sw - w) / 2f; py = (sh - h) / 2f - Ins.ime / 2f
            originX = w / 2f; originY = h / 2f
        } else {
            var x = ax; var y = ay
            if (anchor != null) {
                val loc = IntArray(2); anchor.getLocationInWindow(loc)
                val rl = IntArray(2); root.getLocationInWindow(rl)
                x = loc[0] - rl[0] + anchor.width / 2f; y = loc[1] - rl[1] + anchor.height.toFloat() + T.dp(6)
            }
            px = (x - w / 2f).coerceIn(T.dp(12), sw - w - T.dp(12))
            py = if (y + h > sh - Ins.bottom - T.dp(12)) max(Ins.top + T.dp(8), y - h - T.dp(12) - (anchor?.height ?: 0)) else y
            originX = (x - px).coerceIn(0f, w.toFloat()); originY = (y - py).coerceIn(0f, h.toFloat())
        }

        scrim = object : View(c) {
            val dim = T.fillPaint(0x40000000)
            var a = 0f
            override fun onDraw(canvas: Canvas) { if (alert) { dim.alpha = (0x40 * a).toInt(); canvas.drawPaint(dim) } }
            override fun onTouchEvent(e: MotionEvent): Boolean {
                if (e.actionMasked == MotionEvent.ACTION_DOWN && !alert) dismiss()
                return true
            }
        }
        panel = object : GlassPanel(c) {
            var pressed = -1
            init { radius = if (alert) T.dp(14) else T.dp(14); setWillNotDraw(false); isClickable = true }
            override fun onDraw(canvas: Canvas) {
                var y = 0f
                if (alert) {
                    y = T.dp(20)
                    for (l in titleLines) { y += T.sp(18f); canvas.drawText(l, (width - alertTitleP.measureText(l)) / 2f, y, alertTitleP); y += T.sp(4f) }
                    for (l in msgLines) { y += T.sp(16f); canvas.drawText(l, (width - msgP.measureText(l)) / 2f, y, msgP); y += T.sp(2f) }
                    y = headH
                } else if (titleLines.isNotEmpty()) {
                    y = T.dp(12)
                    for (l in titleLines) { y += T.sp(15f); canvas.drawText(l, (width - titleP.measureText(l)) / 2f, y, titleP); y += T.sp(3f) }
                    y = headH
                    canvas.drawRect(0f, y - T.dp(0.5f), width.toFloat(), y, sepP)
                }
                val side = alert && items.size == 2
                for ((i, it) in items.withIndex()) {
                    val l: Float; val r: Float; val t: Float
                    if (side) { l = if (i == 0) 0f else width / 2f; r = if (i == 0) width / 2f else width.toFloat(); t = y }
                    else { l = 0f; r = width.toFloat(); t = y + i * rowH }
                    if (pressed == i) canvas.drawRect(l, t, r, t + rowH, hiP)
                    if (alert || i > 0) {
                        if (side) { canvas.drawRect(0f, y, width.toFloat(), y + T.dp(0.5f), sepP); if (i == 1) canvas.drawRect(l, t, l + T.dp(0.5f), t + rowH, sepP) }
                        else canvas.drawRect(0f, t, width.toFloat(), t + (if (it.separatorBefore) T.dp(6) else T.dp(0.5f)), if (it.separatorBefore) hiP else sepP)
                    }
                    itemP.color = when { !it.enabled -> T.label3; it.destructive -> T.red; alert -> T.blue; else -> T.label }
                    itemP.typeface = if (alert && i == items.size - 1 && !it.destructive && items.size > 1) T.semibold else T.regular
                    val base = t + rowH / 2f - (itemP.ascent() + itemP.descent()) / 2f
                    if (alert) {
                        val tw = itemP.measureText(it.title)
                        canvas.drawText(it.title, (l + r - tw) / 2f, base, itemP)
                    } else {
                        val x0 = if (items.any { m -> m.checked }) T.dp(40) else T.dp(16)
                        if (it.checked) Icons.draw(canvas, Icons.CHECK, T.dp(22), t + rowH / 2f, T.dp(16), itemP.color)
                        canvas.drawText(it.title, x0, base, itemP)
                        if (it.icon >= 0) Icons.draw(canvas, it.icon, width - T.dp(26), t + rowH / 2f, T.dp(20), itemP.color)
                    }
                }
            }
            fun hit(x: Float, y: Float): Int {
                val yy = y - headH
                if (yy < 0) return -1
                if (alert && items.size == 2) return if (yy < rowH) (if (x < width / 2f) 0 else 1) else -1
                val i = (yy / rowH).toInt(); return if (i in items.indices && items[i].enabled) i else -1
            }
            override fun onTouchEvent(e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        val p = hit(e.x, e.y); if (p != pressed) { if (p >= 0 && pressed >= 0) performHapticFeedback(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK); pressed = p; invalidate() }
                    }
                    MotionEvent.ACTION_UP -> {
                        val p = hit(e.x, e.y); pressed = -1; invalidate()
                        if (p >= 0) { val a = items[p].action; dismiss(); a() }
                    }
                    MotionEvent.ACTION_CANCEL -> { pressed = -1; invalidate() }
                }
                return true
            }
        }
    }

    fun animateIn() {
        panel.pivotX = originX; panel.pivotY = originY
        panel.scaleX = if (alert) 1.15f else 0.3f; panel.scaleY = panel.scaleX; panel.alpha = 0f
        val va = ValueAnimator.ofFloat(0f, 1f).setDuration(if (alert) 220 else 280)
        va.interpolator = if (alert) EASE_OUT else PathInterpolator(0.2f, 1.25f, 0.4f, 1f)
        va.addUpdateListener {
            val f = it.animatedValue as Float
            val s = if (alert) 1.15f - 0.15f * f else 0.3f + 0.7f * f
            panel.scaleX = s; panel.scaleY = s; panel.alpha = min(1f, f * 1.6f)
            (scrim as View).also { v -> v.alpha = 1f; v.invalidate() }
            root.invalidate()
        }
        va.start()
    }

    fun dismiss(immediate: Boolean = false) {
        if (dismissing) return
        dismissing = true
        if (root.popup === this) root.popup = null
        if (immediate) { root.removeView(panel); root.removeView(scrim); return }
        val va = ValueAnimator.ofFloat(1f, 0f).setDuration(180)
        va.addUpdateListener {
            val f = it.animatedValue as Float
            panel.alpha = f; val s = if (alert) 1f else 0.6f + 0.4f * f; panel.scaleX = s; panel.scaleY = s
            root.invalidate()
        }
        va.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) { root.removeView(panel); root.removeView(scrim) }
        })
        va.start()
    }
}

fun View.findRoot(): RootFrame? {
    var v: View? = this
    while (v != null) { if (v is RootFrame) return v; v = v.parent as? View }
    return null
}

fun ViewGroup.place(v: View, l: Int, t: Int, w: Int, h: Int) { v.layout(l, t, l + w, t + h) }

fun FrameLayout.addFill(v: View) = addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
