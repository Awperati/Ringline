package app.ringline

import android.content.Context
import android.graphics.Canvas
import android.media.AudioManager
import android.media.ToneGenerator
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Key layout shared by the dial pad and the in-call keypad. */
object Keys {
    val digits = arrayOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#")
    val letters = arrayOf("", "A B C", "D E F", "G H I", "J K L", "M N O", "P Q R S", "T U V", "W X Y Z", "", "+", "")
    val tones = intArrayOf(
        ToneGenerator.TONE_DTMF_1, ToneGenerator.TONE_DTMF_2, ToneGenerator.TONE_DTMF_3,
        ToneGenerator.TONE_DTMF_4, ToneGenerator.TONE_DTMF_5, ToneGenerator.TONE_DTMF_6,
        ToneGenerator.TONE_DTMF_7, ToneGenerator.TONE_DTMF_8, ToneGenerator.TONE_DTMF_9,
        ToneGenerator.TONE_DTMF_S, ToneGenerator.TONE_DTMF_0, ToneGenerator.TONE_DTMF_P)
}

/** Round keys in a 3 x 4 grid. Used on the Keypad tab and during a call. */
class KeyGrid(c: Context, val inCall: Boolean) {
    var keyR = 0f; var cx0 = 0f; var dx = 0f; var cy0 = 0f; var dy = 0f
    val press = FloatArray(12)
    var down = -1
    private val digitP = T.text(34f, T.regular)
    private val symP = T.text(40f, T.light)
    private val letP = T.text(10f, T.bold).apply { letterSpacing = 0.12f }
    private val keyP = T.fillPaint(0)

    /** Lays out the 4×3 grid above [bottomOfGrid]. Gaps and text scale with the key size. */
    fun layout(width: Int, bottomOfGrid: Float, maxKey: Float) {
        keyR = min(maxKey, width * MAX_R_OF_WIDTH)
        dx = keyR * (2 + GAP_X)
        dy = keyR * (2 + GAP_Y)
        cx0 = width / 2f - dx
        cy0 = bottomOfGrid - keyR - dy * 3
        val s = keyR / T.dp(39)
        digitP.textSize = T.sp(34f) * s; symP.textSize = T.sp(40f) * s; letP.textSize = T.sp(10f) * s
    }

    companion object {
        /** Horizontal and vertical gaps between keys, as a share of the key radius. */
        const val GAP_X = 0.68f
        const val GAP_Y = 0.36f
        /** Widest key radius as a share of the screen width: the grid then spans about 88%. */
        const val MAX_R_OF_WIDTH = 0.12f
    }

    fun center(i: Int): Pair<Float, Float> = (cx0 + (i % 3) * dx) to (cy0 + (i / 3) * dy)

    fun hit(x: Float, y: Float): Int {
        for (i in 0 until 12) {
            val (cx, cy) = center(i)
            if (hypot(x - cx, y - cy) <= keyR * 1.08f) return i
        }
        return -1
    }

    fun draw(c: Canvas) {
        for (i in 0 until 12) {
            val (cx, cy) = center(i)
            val p = press[i]
            if (inCall) {
                keyP.color = 0xFFFFFFFF.toInt(); keyP.alpha = (40 + 120 * p).toInt()
            } else {
                keyP.color = blend(T.keyFill, T.keyPressed, p)
            }
            c.drawCircle(cx, cy, keyR, keyP)
            val fg = if (inCall) 0xFFFFFFFF.toInt() else T.label
            val d = Keys.digits[i]
            val letters = Keys.letters[i]
            if (i == 9 || i == 11) {
                symP.color = fg
                val w = symP.measureText(d)
                val yy = if (i == 9) cy + keyR * 0.48f else cy - (symP.ascent() + symP.descent()) / 2f
                c.drawText(d, cx - w / 2f, yy, symP)
            } else {
                digitP.color = fg
                val w = digitP.measureText(d)
                val base = if (letters.isEmpty() && i != 0) cy - (digitP.ascent() + digitP.descent()) / 2f else cy + keyR * 0.12f
                c.drawText(d, cx - w / 2f, base, digitP)
                if (letters.isNotEmpty()) {
                    letP.color = fg
                    val lw = letP.measureText(letters)
                    c.drawText(letters, cx - lw / 2f, cy + keyR * 0.5f, letP)
                }
            }
        }
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        val ia = 1 - t
        val r = ((a shr 16 and 255) * ia + (b shr 16 and 255) * t).toInt()
        val g = ((a shr 8 and 255) * ia + (b shr 8 and 255) * t).toInt()
        val bl = ((a and 255) * ia + (b and 255) * t).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
    }
}

/** The Keypad tab. */
class KeypadPage(c: Context, val main: MainActivity) : View(c) {
    var number = StringBuilder()
    private val grid = KeyGrid(c, inCall = false)
    private var tone: ToneGenerator? = null
    private val numP = T.text(40f, T.regular)
    private val addP = T.text(17f, T.regular, T.blue)
    private val matchP = T.text(15f, T.regular, T.label2)
    private val callP = T.fillPaint(T.green)
    private var callPressed = false
    private var delPressed = false
    private var delAlpha = 0f
    private var lastTouch = 0L
    private var match: String? = null

    private var callCx = 0f; private var callCy = 0f
    private var delCx = 0f

    private val fade = object : Runnable {
        override fun run() {
            var more = false
            for (i in 0 until 12) if (i != grid.down && grid.press[i] > 0f) { grid.press[i] = max(0f, grid.press[i] - 0.09f); more = true }
            val target = if (number.isNotEmpty()) 1f else 0f
            if (delAlpha != target) { delAlpha = if (target > delAlpha) min(1f, delAlpha + 0.15f) else max(0f, delAlpha - 0.15f); more = true }
            invalidate()
            if (more) postOnAnimation(this)
        }
    }

    private val longPress = Runnable {
        val k = grid.down
        val alt = when (k) { 10 -> '+'; 9 -> ','; 11 -> ';'; else -> null }
        if (alt != null && number.isNotEmpty()) {
            number.setLength(number.length - 1); number.append(alt)
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); changed()
        }
    }
    private var delRepeat = 0
    private val delRun = object : Runnable {
        override fun run() {
            if (!delPressed || number.isEmpty()) return
            number.setLength(number.length - 1); changed()
            delRepeat++
            postDelayed(this, if (delRepeat > 10) 40L else 100L)
        }
    }
    private val pasteRun = Runnable {
        val root = findRoot() ?: return@Runnable
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val items = ArrayList<MenuItem>()
        val clip = Act.pasteText(context)?.let { Num.digitsOnly(it) }
        if (!clip.isNullOrEmpty()) items.add(MenuItem("Paste", Icons.COPY) { number.setLength(0); number.append(clip); changed() })
        if (number.isNotEmpty()) items.add(MenuItem("Copy", Icons.COPY) { Act.copy(context, number.toString()) })
        if (items.isNotEmpty()) Popup.menu(root, null, width / 2f, Ins.top + T.dp(110), items)
    }

    fun set(n: String) { number.setLength(0); number.append(Num.digitsOnly(n)); changed() }

    private fun changed() {
        match = null
        if (number.length >= 3) {
            val cd = Repo.contacts; val ci = cd.byNumber(number.toString())
            if (ci >= 0) match = cd.name[ci] + "  " + cd.typeOf(number.toString())
        }
        removeCallbacks(fade); postOnAnimation(fade)
        invalidate()
    }

    /** Insets changed: the room for the keys did too. */
    fun relayoutForInsets() { if (width > 0) { onSizeChanged(width, height, width, height); invalidate() } }

    /** Key and call-button radius. Grows to fill tall screens, limited by width. */
    private var keyR = 0f

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        // Room below the number display for 4 rows of keys, the call row and the gaps between:
        // 10 radii of keys plus 4 vertical gaps.
        val bottom = h - Ins.tabBarSpace() - T.dp(26)
        val room = bottom - Ins.top - T.dp(140)
        keyR = minOf(room / (10 + 4 * KeyGrid.GAP_Y), w * KeyGrid.MAX_R_OF_WIDTH, T.dp(56)).coerceAtLeast(T.dp(28))
        callCy = bottom - keyR
        callCx = w / 2f
        grid.layout(w, callCy - keyR * (1 + KeyGrid.GAP_Y), keyR)
        keyR = grid.keyR
        delCx = w / 2f + grid.dx
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(T.bg)
        val s = number.toString()
        if (s.isNotEmpty()) {
            val shown = Num.format(s).ifEmpty { s }
            numP.textSize = T.sp(40f)
            while (numP.measureText(shown) > width - T.dp(40) && numP.textSize > T.sp(20f)) numP.textSize -= T.sp(2f)
            val top = grid.cy0 - grid.keyR
            val y = Ins.top + (top - Ins.top) * 0.45f
            c.drawText(shown, (width - numP.measureText(shown)) / 2f, y, numP)
            val m = match
            if (m != null) c.drawText(m, (width - matchP.measureText(m)) / 2f, y + T.dp(32), matchP)
            else c.drawText("Add Number", (width - addP.measureText("Add Number")) / 2f, y + T.dp(34), addP)
        }
        grid.draw(c)
        val callR = keyR
        callP.color = T.green; if (callPressed) callP.color = darker(T.green)
        c.drawCircle(callCx, callCy, callR, callP)
        Icons.draw(c, Icons.PHONE, callCx, callCy, callR * 0.82f, 0xFFFFFFFF.toInt())
        if (delAlpha > 0f) Icons.draw(c, Icons.BACKSPACE, delCx, callCy, keyR * 0.77f, if (delPressed) T.label else T.keyPressed.let { if (T.dark) 0xFF8E8E93.toInt() else 0xFFA0A0A5.toInt() }, (255 * delAlpha).toInt())
    }

    private fun darker(c: Int): Int = (c and 0xFF000000.toInt()) or (((c shr 16 and 255) * 4 / 5) shl 16) or (((c shr 8 and 255) * 4 / 5) shl 8) or ((c and 255) * 4 / 5)

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouch = System.currentTimeMillis()
                val k = grid.hit(e.x, e.y)
                val callR = keyR
                if (k >= 0) {
                    grid.down = k; grid.press[k] = 1f
                    number.append(Keys.digits[k]); changed()
                    startTone(k)
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    if (k == 10 || k == 9 || k == 11) postDelayed(longPress, 520)
                } else if (hypot(e.x - callCx, e.y - callCy) < callR) { callPressed = true; invalidate() }
                else if (number.isNotEmpty() && hypot(e.x - delCx, e.y - callCy) < callR) {
                    delPressed = true; delRepeat = 0
                    number.setLength(number.length - 1); changed()
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    postDelayed(delRun, 500)
                } else if (e.y < grid.cy0 - grid.keyR) postDelayed(pasteRun, 500)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress); removeCallbacks(delRun); removeCallbacks(pasteRun)
                stopTone()
                if (grid.down >= 0) { grid.down = -1; removeCallbacks(fade); postOnAnimation(fade) }
                if (callPressed && e.actionMasked == MotionEvent.ACTION_UP) {
                    performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    if (number.isEmpty()) set(Prefs.lastDialed(context))
                    else {
                        val n = number.toString()
                        Act.call(main, n)
                        postDelayed({ number.setLength(0); changed() }, 600)
                    }
                }
                callPressed = false; delPressed = false
                invalidate()
            }
        }
        return true
    }

    fun onAddNumberTap(x: Float, y: Float): Boolean = false

    private fun startTone(k: Int) {
        val on = try { Settings.System.getInt(context.contentResolver, Settings.System.DTMF_TONE_WHEN_DIALING, 1) == 1 } catch (_: Exception) { true }
        if (!on) return
        val am = context.getSystemService(AudioManager::class.java)
        if (am != null && (am.ringerMode != AudioManager.RINGER_MODE_NORMAL)) return
        if (tone == null) tone = try { ToneGenerator(AudioManager.STREAM_DTMF, 80) } catch (_: Exception) { null }
        tone?.startTone(Keys.tones[k], 150)
    }
    private fun stopTone() { /* Tones end by themselves after 150 ms, so a quick tap still sounds. */ }

    fun releaseTone() { tone?.release(); tone = null }

    /** Tap on "Add Number" area. */
    fun addNumberMenu() {
        val root = findRoot() ?: return
        val n = number.toString()
        Popup.menu(root, null, width / 2f, Ins.top + T.dp(140), listOf(
            MenuItem("Create New Contact", Icons.PERSON_ADD) { main.push(EditContactScreen(context, main, -1L, n)) },
            MenuItem("Add to Existing Contact", Icons.PERSON) { Act.addToExisting(main, n) },
        ))
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP && number.isNotEmpty() && match == null) {
            val top = grid.cy0 - grid.keyR
            val y = Ins.top + (top - Ins.top) * 0.45f
            if (e.y in (y + T.dp(10))..(y + T.dp(46)) && kotlin.math.abs(e.x - width / 2f) < T.dp(80) && grid.down < 0 && !callPressed) {
                removeCallbacks(pasteRun); addNumberMenu(); return true
            }
        }
        return super.dispatchTouchEvent(e)
    }
}
