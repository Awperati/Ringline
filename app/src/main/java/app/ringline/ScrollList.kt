package app.ringline

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * One view that draws a whole scrolling list: a large title, an optional header,
 * then rows. No child views, no layout passes. Handles fling, rubber band,
 * tap, touch and hold, and swipe-left row actions.
 */
abstract class ScrollList(c: Context) : View(c) {
    var scroll = 0f; protected set
    var onScrolled: ((Float) -> Unit)? = null
    open val title: String? = null
    open val grouped = false

    protected val sc = OverScroller(c)
    private var vt: VelocityTracker? = null
    private val slop = ViewConfiguration.get(c).scaledTouchSlop.toFloat()
    private val minFling = ViewConfiguration.get(c).scaledMinimumFlingVelocity.toFloat()
    private val maxFling = ViewConfiguration.get(c).scaledMaximumFlingVelocity.toFloat()

    // Row geometry, filled by measureRows().
    protected var rowTop = FloatArray(0)
    protected var rowCount = 0
    protected var contentH = 0f

    protected val titleP = T.text(34f, T.bold)
    protected val bgP = T.fillPaint(T.bg)
    protected val hiP = T.fillPaint(if (T.dark) 0xFF2C2C2E.toInt() else 0xFFD1D1D6.toInt())
    protected val sepP = T.fillPaint(T.sep)
    protected val cellP = T.fillPaint(T.cell)
    protected val rr = RectF()

    private var downX = 0f; private var downY = 0f; private var lastY = 0f
    private var mode = 0 // 0 none, 1 scroll, 2 swipe, 3 longpressed, 4 eaten
    protected var pressedRow = -1
    private var caught = false

    // Swipe actions
    protected var openRow = -1
    protected var openOffset = 0f
    private var swipeRow = -1
    private var swipeStart = 0f
    private var offAnim: ValueAnimator? = null

    private val longPress = Runnable {
        if (mode == 0 && pressedRow >= -2) {
            mode = 3
            val r = rowAt(downY)
            if (r >= 0) { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); onRowLongPress(r, downX, downY) }
            else if (r == -2) { if (onHeaderLongPress(downX, downY + scroll)) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
            pressedRow = -1; invalidate()
        }
    }
    private val showPress = Runnable { if (mode == 0) { pressedRow = rowAt(downY).let { if (it >= 0 && rowPressable(it)) it else -1 }; invalidate() } }

    // ---- Geometry supplied by subclasses ----
    /** Space above the large title: status bar and top buttons. */
    open fun topSpace(): Float = Ins.top + T.dp(52)
    open fun titleHeight(): Float = if (title != null) T.dp(52) else 0f
    open fun headerHeight(): Float = 0f
    open fun bottomSpace(): Float = Ins.tabBarSpace()
    /** Fill rowTop (content coordinates, relative to rows start) and rowCount; return total row height. */
    abstract fun measureRows(): Float
    abstract fun drawRow(c: Canvas, i: Int, top: Float, bottom: Float)
    open fun drawHeader(c: Canvas, top: Float) {}
    open fun drawOverlay(c: Canvas) {}
    open fun rowPressable(i: Int) = true
    open fun onRowTap(i: Int, x: Float, y: Float) {}
    open fun onRowLongPress(i: Int, x: Float, y: Float) {}
    open fun onHeaderTap(x: Float, y: Float) {}
    open fun onHeaderLongPress(x: Float, y: Float) = false
    /** Widths of swipe actions for row i, or null. Index 0 is the outermost, used by a full swipe. */
    open fun swipeActions(i: Int): IntArray? = null
    open fun drawAction(c: Canvas, i: Int, action: Int, l: Float, t: Float, r: Float, b: Float) {}
    open fun onAction(i: Int, action: Int) {}

    fun rowsStart(): Float = topSpace() + titleHeight() + headerHeight()
    fun maxScroll(): Float = max(0f, rowsStart() + contentH + bottomSpace() - height)

    fun relayout() {
        contentH = measureRows()
        if (sc.isFinished && scroll > maxScroll()) scroll = maxScroll()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { relayout() }

    fun scrollToTop() { sc.forceFinished(true); animateScroll(0f) }
    fun scrollTo(y: Float) { sc.forceFinished(true); scroll = y.coerceIn(0f, maxScroll()); onScrolled?.invoke(scroll); invalidate() }
    private fun animateScroll(to: Float) {
        sc.startScroll(0, scroll.toInt(), 0, (to - scroll).toInt(), 350); postInvalidateOnAnimation()
    }

    /** Row under a view y, -2 for the header, -1 for nothing. */
    fun rowAt(y: Float): Int {
        val cy = y + scroll - rowsStart()
        if (cy < 0) return if (y + scroll >= topSpace() + titleHeight()) -2 else -3
        var lo = 0; var hi = rowCount - 1; var ans = -1
        while (lo <= hi) { val m = (lo + hi) ushr 1; if (rowTop[m] <= cy) { ans = m; lo = m + 1 } else hi = m - 1 }
        if (ans < 0) return -1
        val bottom = if (ans + 1 < rowCount) rowTop[ans + 1] else contentH
        return if (cy < bottom) ans else -1
    }
    fun rowBounds(i: Int): Pair<Float, Float> {
        val t = rowsStart() + rowTop[i] - scroll
        val b = rowsStart() + (if (i + 1 < rowCount) rowTop[i + 1] else contentH) - scroll
        return t to b
    }

    override fun computeScroll() {
        if (sc.computeScrollOffset()) {
            scroll = sc.currY.toFloat(); onScrolled?.invoke(scroll); postInvalidateOnAnimation()
        }
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(if (grouped) T.groupedBg else T.bg)
        val rs = rowsStart()
        title?.let {
            titleP.color = T.label
            val y = topSpace() + T.dp(41) - scroll
            if (y > -T.dp(60)) c.drawText(it, T.dp(16), y, titleP)
        }
        val hh = headerHeight()
        if (hh > 0) {
            val ht = topSpace() + titleHeight() - scroll
            if (ht + hh > 0 && ht < height) drawHeader(c, ht)
        }
        // Visible rows only.
        val first = rowAt(0f).let { if (it < 0) 0 else it }
        var i = first
        while (i < rowCount) {
            val t = rs + rowTop[i] - scroll
            if (t > height) break
            val b = rs + (if (i + 1 < rowCount) rowTop[i + 1] else contentH) - scroll
            if (b >= 0) {
                val off = if (i == openRow || i == swipeRow) openOffset else 0f
                if (off < 0) {
                    val acts = swipeActions(i)
                    if (acts != null) {
                        val total = -off
                        var x = width.toFloat()
                        val sum = acts.sum().toFloat()
                        for ((k, w) in acts.withIndex()) {
                            val ww = if (k == 0 && acts.size > 1) w * total / sum + max(0f, total - sum) else w * total / sum
                            drawAction(c, i, k, x - ww, t, x, b); x -= ww
                        }
                    }
                    c.save(); c.clipRect(0f, t, width + off, b); c.translate(off, 0f)
                    drawRow(c, i, t, b); c.restore()
                } else drawRow(c, i, t, b)
            }
            i++
        }
        drawOverlay(c)
    }

    protected fun drawPressed(c: Canvas, i: Int, t: Float, b: Float, l: Float = 0f, r: Float = width.toFloat()) {
        if (i == pressedRow) c.drawRect(l, t, r, b, hiP)
    }

    private fun closeOpenRow(): Boolean {
        if (openRow < 0) return false
        animateOffset(0f) { openRow = -1 }
        return true
    }
    private fun animateOffset(to: Float, end: (() -> Unit)? = null) {
        offAnim?.cancel()
        val from = openOffset
        offAnim = ValueAnimator.ofFloat(0f, 1f).setDuration(260).apply {
            interpolator = EASE_OUT
            addUpdateListener { openOffset = from + (to - from) * (it.animatedValue as Float); invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { if (offAnim === a) { offAnim = null; end?.invoke(); invalidate() } }
            })
            start()
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (vt == null) vt = VelocityTracker.obtain()
        vt!!.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                caught = !sc.isFinished
                sc.forceFinished(true)
                downX = e.x; downY = e.y; lastY = e.y; mode = 0
                if (openRow >= 0) {
                    val r = rowAt(e.y)
                    if (r != openRow || e.x < width + openOffset) { closeOpenRow(); mode = 4; return true }
                }
                if (!caught) { postDelayed(showPress, 60); postDelayed(longPress, 480) }
                pressedRow = -1
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX; val dy = e.y - downY
                if (mode == 0) {
                    if (abs(dy) > slop && abs(dy) > abs(dx)) { mode = 1; lastY = e.y; cancelPress() }
                    else if (dx < -slop && abs(dx) > abs(dy) * 1.3f) {
                        val r = rowAt(downY)
                        if (r >= 0 && swipeActions(r) != null) {
                            mode = 2; swipeRow = r; cancelPress(); swipeStart = if (openRow == r) openOffset else 0f
                            if (openRow != r) { openRow = -1; openOffset = 0f }
                            offAnim?.cancel(); offAnim = null
                        } else { mode = 1; cancelPress() }
                    } else if (abs(dx) > slop) { mode = 1; cancelPress() }
                }
                if (mode == 1) {
                    var d = lastY - e.y; lastY = e.y
                    val ms = maxScroll()
                    if ((scroll < 0 && d < 0) || (scroll > ms && d > 0)) d *= 0.42f
                    scroll += d; onScrolled?.invoke(scroll); invalidate()
                } else if (mode == 2) {
                    val total = swipeActions(swipeRow)!!.sum().toFloat()
                    var off = min(0f, swipeStart + dx)
                    if (-off > total) off = -total - (-off - total) * 0.6f
                    val wasFull = -openOffset > width * 0.6f
                    openOffset = off
                    val isFull = -off > width * 0.6f
                    if (isFull != wasFull) performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val up = e.actionMasked == MotionEvent.ACTION_UP
                removeCallbacks(showPress); removeCallbacks(longPress)
                vt!!.computeCurrentVelocity(1000, maxFling)
                val vy = vt!!.yVelocity; val vx = vt!!.xVelocity
                vt!!.recycle(); vt = null
                when (mode) {
                    0 -> if (up && !caught) {
                        val r = rowAt(e.y)
                        val pr = pressedRow
                        if (r >= 0) { pressedRow = r; invalidate(); postDelayed({ if (pressedRow == r) { pressedRow = -1; invalidate() } }, 120); onRowTap(r, e.x, e.y + 0f) }
                        else if (r == -2) onHeaderTap(e.x, e.y + scroll)
                        if (pr != r && r < 0) { pressedRow = -1; invalidate() }
                    } else { pressedRow = -1; invalidate() }
                    1 -> fling(if (up) -vy else 0f)
                    2 -> {
                        val r = swipeRow; swipeRow = -1
                        val acts = swipeActions(r)
                        val total = acts?.sum()?.toFloat() ?: 0f
                        if (-openOffset > width * 0.6f && acts != null) {
                            openRow = r
                            animateOffset(-width.toFloat()) { openRow = -1; openOffset = 0f; onAction(r, 0) }
                        } else if (-openOffset > total / 2f || vx < -minFling * 8) { openRow = r; animateOffset(-total) }
                        else { openRow = r; animateOffset(0f) { openRow = -1 } }
                    }
                    else -> { pressedRow = -1; invalidate() }
                }
                mode = 0
            }
        }
        return true
    }

    private fun cancelPress() { removeCallbacks(showPress); removeCallbacks(longPress); if (pressedRow != -1) { pressedRow = -1; invalidate() } }

    private fun fling(v: Float) {
        val ms = maxScroll().toInt()
        if (scroll < 0 || scroll > ms) {
            sc.springBack(0, scroll.toInt(), 0, 0, 0, ms)
        } else if (abs(v) > minFling) {
            sc.fling(0, scroll.toInt(), 0, v.toInt(), 0, 0, 0, ms, 0, T.dpi(60))
        }
        postInvalidateOnAnimation()
    }

    /** Called when the data under the list changes. Keeps an open row closed. */
    fun dataChanged() {
        openRow = -1; openOffset = 0f; swipeRow = -1
        relayout()
        if (scroll > maxScroll()) scroll = maxScroll()
    }

    // ---- Shared drawing helpers ----
    protected fun ellipsize(p: Paint, s: String, maxW: Float): String {
        if (p.measureText(s) <= maxW) return s
        val n = p.breakText(s, true, max(0f, maxW - p.measureText("…")), null)
        return s.substring(0, max(0, n)) + "…"
    }
}
