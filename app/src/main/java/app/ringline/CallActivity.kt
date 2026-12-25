package app.ringline

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Bundle
import android.telecom.Call
import android.telecom.CallEndpoint
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** The incoming-call and in-call screen. Shown over the lock screen. */
class CallActivity : Activity() {
    companion object {
        var visible = false
        fun open(c: Context) {
            try { c.startActivity(Intent(c, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)) } catch (_: Exception) {}
        }
    }

    lateinit var root: RootFrame
    private lateinit var view: InCallView
    private lateinit var bg: CallBackground
    private val listener: () -> Unit = { refresh() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        T.init(this); Num.init(this)
        root = RootFrame(this)
        val content = FrameLayout(this)
        bg = CallBackground(this)
        view = InCallView(this, this)
        content.addFill(bg); content.addFill(view)
        root.addFill(content)
        setContentView(root)
        window.addFlags(WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON)
        window.insetsController?.setSystemBarsAppearance(0, android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        root.setOnApplyWindowInsetsListener { _, ins ->
            val bars = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            Ins.top = bars.top; Ins.bottom = bars.bottom; view.requestLayout(); view.invalidate(); WindowInsets.CONSUMED
        }
        handle(intent)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); handle(i) }
    private fun handle(i: Intent?) { if (i?.getBooleanExtra("answer", false) == true) { Calls.answer(); i.removeExtra("answer") } }

    override fun onStart() { super.onStart(); visible = true; Calls.listen(listener); Calls.changed() }
    override fun onStop() { super.onStop(); visible = false; Calls.unlisten(listener); Calls.changed() }

    private fun refresh() {
        val shown = Calls.ringing() ?: Calls.active()
        bg.setPhoto(shown?.let { Calls.whoOf(it).photo })
        view.update()
        if (!Calls.live()) {
            // Show "Call Ended" briefly, then close.
            view.postDelayed({ if (!Calls.live()) finishAndRemoveTask() }, 1200)
        }
    }

    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        // Volume or power while ringing silences it, as on most phones. Telecom does the silencing.
        if ((code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP) && Calls.ringing() != null) {
            getSystemService(android.telecom.TelecomManager::class.java)?.silenceRinger(); return true
        }
        return super.onKeyDown(code, e)
    }

    @Deprecated("Back leaves the call screen. The call goes on.")
    override fun onBackPressed() { if (!root.closePopup()) { if (view.keypadOpen) view.closeKeypad() else super.onBackPressed() } }

    fun locked() = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
}

/** The caller's photo, blurred, or a calm dark gradient. Drawn once; no frames while idle. */
class CallBackground(c: Context) : View(c) {
    private var photo: String? = null
    private val p = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint()
    private var bmp: Bitmap? = null
    fun setPhoto(uri: String?) {
        if (uri == photo) return
        photo = uri; bmp = null
        if (uri != null) Bg.run {
            val b = try {
                android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, android.net.Uri.parse(uri))) { d, _, _ -> d.setTargetSize(256, 256) }
            } catch (_: Exception) { null }
            Bg.ui { if (photo == uri) { bmp = b; setRenderEffect(if (b != null) RenderEffect.createBlurEffect(T.dp(40), T.dp(40), Shader.TileMode.CLAMP) else null); invalidate() } }
        } else { setRenderEffect(null); invalidate() }
    }
    override fun onDraw(c: Canvas) {
        val b = bmp
        if (b != null) {
            val s = max(width.toFloat() / b.width, height.toFloat() / b.height)
            val w = b.width * s; val h = b.height * s
            c.drawBitmap(b, null, RectF((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2), p)
            shade.shader = null; shade.color = 0x73000000; c.drawPaint(shade)
        } else {
            shade.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), 0xFF39414E.toInt(), 0xFF0E1014.toInt(), Shader.TileMode.CLAMP)
            c.drawPaint(shade)
        }
    }
}

class InCallView(c: Context, val act: CallActivity) : View(c) {
    private val nameP = T.text(30f, T.regular, 0xFFFFFFFF.toInt())
    private val statusP = T.text(17f, T.regular, 0xCCFFFFFF.toInt())
    private val labelP = T.text(13f, T.medium, 0xFFFFFFFF.toInt())
    private val smallP = T.text(15f, T.regular, 0xFFFFFFFF.toInt())
    private val circleP = T.fillPaint(0x33FFFFFF)
    private val onP = T.fillPaint(0xFFFFFFFF.toInt())
    private val redP = T.fillPaint(0xFFF2453D.toInt())
    private val greenP = T.fillPaint(0xFF2DBE60.toInt())
    private val trackP = T.fillPaint(0x33FFFFFF)
    private val shineP = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = T.sp(21f); typeface = T.regular }
    private val rr = RectF()

    var keypadOpen = false; private set
    private val keys = KeyGrid(c, inCall = true)
    private val typed = StringBuilder()

    // Button geometry
    private var btnR = 0f; private var colX = FloatArray(3); private var rowY = FloatArray(2); private var endY = 0f
    private var pressed = -1     // 0..5 grid, 6 end, 7 accept, 8 decline, 9 remind, 10 message, 11 hide, 12..14 waiting
    private var muteHeld = false

    // Slide to answer
    private var knob = 0f; private var sliding = false
    private var shine = 0f

    private val tick = object : Runnable {
        override fun run() { invalidate(); if (isAttachedToWindow && Calls.active()?.let { Calls.state(it) == Call.STATE_ACTIVE } == true) postDelayed(this, 1000) }
    }
    private val shimmer = object : Runnable {
        override fun run() { shine = (shine + 0.012f) % 1.6f; invalidate(); if (isAttachedToWindow && Calls.ringing() != null && act.locked()) postOnAnimation(this) }
    }
    private val holdRun = Runnable { muteHeld = true; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); Calls.hold(); pressed = -1; invalidate() }

    fun update() {
        removeCallbacks(tick); post(tick)
        removeCallbacks(shimmer); if (Calls.ringing() != null && act.locked()) postOnAnimation(shimmer)
        if (Calls.ringing() == null) { knob = 0f; sliding = false }
        invalidate()
    }

    fun closeKeypad() { keypadOpen = false; invalidate() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { geometry() }
    private fun geometry() {
        btnR = min(T.dp(39), width * 0.105f)
        val gap = min(T.dp(30), width * 0.08f)
        val dx = btnR * 2 + gap
        colX = floatArrayOf(width / 2f - dx, width / 2f, width / 2f + dx)
        endY = height - Ins.bottom - T.dp(56) - btnR
        rowY = floatArrayOf(endY - btnR * 2 - T.dp(90) - btnR * 2 - T.dp(30), endY - btnR * 2 - T.dp(70))
        keys.layout(width, endY - btnR - T.dp(28), T.dp(39))
    }

    // ---- Drawing ----
    override fun onDraw(c: Canvas) {
        if (rowY[0] == 0f) geometry()
        val ring = Calls.ringing(); val a = Calls.active()
        val main = ring ?: a ?: Calls.ended
        val who = main?.let { if (Calls.list.contains(it)) Calls.whoOf(it) else Calls.endedWho } ?: Who("", "", null, false)
        val top = Ins.top + T.dp(56)
        // Header: name and status, or typed digits when the keypad is open.
        if (keypadOpen && typed.isNotEmpty() && ring == null) {
            val s = typed.toString(); nameP.textSize = T.sp(34f)
            while (nameP.measureText(s) > width - T.dp(40) && nameP.textSize > T.sp(18f)) nameP.textSize -= T.sp(2f)
            c.drawText(s, (width - nameP.measureText(s)) / 2f, top + T.dp(30), nameP)
        } else {
            nameP.textSize = T.sp(30f)
            val n = who.name
            while (nameP.measureText(n) > width - T.dp(40) && nameP.textSize > T.sp(18f)) nameP.textSize -= T.sp(1f)
            c.drawText(n, (width - nameP.measureText(n)) / 2f, top + T.dp(30), nameP)
            val st = status(ring, a, who)
            c.drawText(st, (width - statusP.measureText(st)) / 2f, top + T.dp(60), statusP)
            val h = Calls.held()
            if (ring == null && h != null) {
                val s = Calls.whoOf(h).name + " · on hold"
                c.drawText(s, (width - smallP.measureText(s)) / 2f, top + T.dp(90), smallP)
            }
        }
        when {
            ring != null && a != null -> drawWaiting(c)
            ring != null -> drawIncoming(c)
            a != null -> if (keypadOpen) drawKeypad(c) else drawGrid(c, a)
            else -> {}
        }
    }

    private fun status(ring: Call?, a: Call?, who: Who): String {
        if (ring != null) return if (who.label.isNotEmpty()) who.label else if (who.known) "mobile" else "incoming call"
        if (a == null) return "Call Ended"
        return when (Calls.state(a)) {
            Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_NEW, Call.STATE_SELECT_PHONE_ACCOUNT -> "calling" + (if (who.label.isNotEmpty()) " ${who.label}" else "") + "…"
            Call.STATE_HOLDING -> "on hold"
            Call.STATE_ACTIVE -> { val ct = a.details.connectTimeMillis; if (ct > 0) Fmt.duration(((System.currentTimeMillis() - ct) / 1000).toInt()) else "0:00" }
            Call.STATE_DISCONNECTING -> "ending…"
            else -> ""
        }
    }

    private fun button(c: Canvas, i: Int, x: Float, y: Float, icon: Int, label: String, on: Boolean, enabled: Boolean) {
        val alpha = if (enabled) 255 else 90
        val p = if (on) onP else circleP
        p.alpha = if (on) alpha else (if (pressed == i) 0x80 else 0x33) * alpha / 255
        c.drawCircle(x, y, btnR, p)
        Icons.draw(c, icon, x, y, btnR * 0.72f, if (on) 0xFF1B1C20.toInt() else 0xFFFFFFFF.toInt(), alpha)
        labelP.alpha = alpha
        c.drawText(label, x - labelP.measureText(label) / 2f, y + btnR + T.dp(22), labelP)
    }

    private fun drawGrid(c: Canvas, a: Call) {
        val held = Calls.state(a) == Call.STATE_HOLDING
        val audioIcon = if (Calls.onBluetooth()) Icons.BLUETOOTH else Icons.SPEAKER
        button(c, 0, colX[0], rowY[0], audioIcon, if (Calls.hasBluetooth()) "Audio" else "Speaker", Calls.onSpeaker() || Calls.onBluetooth(), true)
        button(c, 1, colX[1], rowY[0], Icons.VIDEO, "Video", false, false)
        button(c, 2, colX[2], rowY[0], Icons.MUTE, "Mute", Calls.muted, true)
        button(c, 3, colX[0], rowY[1], if (held) Icons.PAUSE else Icons.MORE, if (held) "On Hold" else "More", held, true)
        drawEnd(c, colX[1], rowY[1])
        button(c, 5, colX[2], rowY[1], Icons.KEYPAD, "Keypad", false, true)
        if (Calls.muted) { redP.alpha = 255 }
    }

    private fun drawEnd(c: Canvas, x: Float, y: Float) {
        // The red End button sits in the middle of the bottom row.
        redP.alpha = if (pressed == 6) 200 else 255
        c.drawCircle(x, endY, btnR, redP)
        Icons.draw(c, Icons.END, x, endY, btnR * 0.85f, 0xFFFFFFFF.toInt())
        @Suppress("UNUSED_EXPRESSION") y
    }

    private fun drawKeypad(c: Canvas) {
        keys.draw(c)
        drawEnd(c, width / 2f, endY)
        val s = "Hide"
        c.drawText(s, colX[2] - smallP.measureText(s) / 2f, endY - (smallP.ascent() + smallP.descent()) / 2f, smallP)
    }

    private fun smallAction(c: Canvas, i: Int, x: Float, y: Float, icon: Int, label: String) {
        circleP.alpha = if (pressed == i) 0x80 else 0x33
        c.drawCircle(x, y, T.dp(22), circleP)
        Icons.draw(c, icon, x, y, T.dp(20), 0xFFFFFFFF.toInt())
        c.drawText(label, x - labelP.measureText(label) / 2f, y + T.dp(40), labelP)
    }

    private fun drawIncoming(c: Canvas) {
        val actionsY = if (act.locked()) endY - T.dp(140) else rowY[1] - T.dp(10)
        smallAction(c, 9, colX[0], actionsY, Icons.CLOCK, "Remind Me")
        smallAction(c, 10, colX[2], actionsY, Icons.MESSAGE, "Message")
        if (act.locked()) {
            // Slide to answer
            val l = T.dp(32); val r = width - T.dp(32); val h = T.dp(76)
            rr.set(l, endY - h / 2, r, endY + h / 2)
            c.drawRoundRect(rr, h / 2, h / 2, trackP)
            val kr = h / 2 - T.dp(5)
            val travel = r - l - kr * 2 - T.dp(10)
            val kx = l + T.dp(5) + kr + travel * knob
            val text = "slide to answer"
            val tw = shineP.measureText(text)
            val tx = (l + r) / 2f - tw / 2f + kr * 0.7f
            shineP.shader = LinearGradient(tx + tw * (shine - 0.4f), 0f, tx + tw * (shine + 0.0f), 0f,
                intArrayOf(0x80FFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0x80FFFFFF.toInt()), null, Shader.TileMode.CLAMP)
            shineP.alpha = ((1 - knob * 2.5f).coerceIn(0f, 1f) * 255).toInt()
            c.drawText(text, tx, endY - (shineP.ascent() + shineP.descent()) / 2f, shineP)
            greenP.alpha = 255
            c.drawCircle(kx, endY, kr, greenP)
            Icons.draw(c, Icons.PHONE, kx, endY, kr * 0.95f, 0xFFFFFFFF.toInt())
        } else {
            redP.alpha = if (pressed == 8) 200 else 255; greenP.alpha = if (pressed == 7) 200 else 255
            c.drawCircle(colX[0], endY, btnR, redP); Icons.draw(c, Icons.END, colX[0], endY, btnR * 0.85f, 0xFFFFFFFF.toInt())
            c.drawCircle(colX[2], endY, btnR, greenP); Icons.draw(c, Icons.PHONE, colX[2], endY, btnR * 0.8f, 0xFFFFFFFF.toInt())
            c.drawText("Decline", colX[0] - labelP.measureText("Decline") / 2f, endY + btnR + T.dp(22), labelP)
            c.drawText("Accept", colX[2] - labelP.measureText("Accept") / 2f, endY + btnR + T.dp(22), labelP)
        }
    }

    /** A second call while one is active. */
    private val waitLabels = arrayOf("End & Accept", "Hold & Accept", "Decline")
    private fun drawWaiting(c: Canvas) {
        smallAction(c, 9, colX[0], rowY[0], Icons.CLOCK, "Remind Me")
        smallAction(c, 10, colX[2], rowY[0], Icons.MESSAGE, "Message")
        val h = T.dp(56)
        for (i in 0 until 3) {
            val y = rowY[1] - T.dp(30) + i * (h + T.dp(12))
            rr.set(T.dp(32), y, width - T.dp(32), y + h)
            val p = when (i) { 2 -> redP; else -> greenP }
            p.alpha = if (pressed == 12 + i) 200 else 255
            c.drawRoundRect(rr, h / 2, h / 2, p)
            smallP.color = 0xFFFFFFFF.toInt()
            c.drawText(waitLabels[i], rr.centerX() - smallP.measureText(waitLabels[i]) / 2f, rr.centerY() - (smallP.ascent() + smallP.descent()) / 2f, smallP)
        }
    }

    // ---- Touch ----
    private fun hitGrid(x: Float, y: Float): Int {
        for (r in 0..1) for (k in 0..2) if (hypot(x - colX[k], y - rowY[r]) < btnR * 1.1f) return r * 3 + k
        if (hypot(x - width / 2f, y - endY) < btnR * 1.1f) return 6
        return -1
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val ring = Calls.ringing(); val a = Calls.active()
        val x = e.x; val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = -1
                if (ring != null) {
                    val actionsY = if (a != null) rowY[0] else if (act.locked()) endY - T.dp(140) else rowY[1] - T.dp(10)
                    if (hypot(x - colX[0], y - actionsY) < T.dp(34)) pressed = 9
                    else if (hypot(x - colX[2], y - actionsY) < T.dp(34)) pressed = 10
                    else if (a != null) {
                        val h = T.dp(56)
                        for (i in 0 until 3) { val ty = rowY[1] - T.dp(30) + i * (h + T.dp(12)); if (y in ty..(ty + h) && x in T.dp(32)..(width - T.dp(32))) pressed = 12 + i }
                    } else if (act.locked()) {
                        val l = T.dp(32); val kr = T.dp(38) - T.dp(5)
                        val travel = width - T.dp(64) - kr * 2 - T.dp(10)
                        val kx = l + T.dp(5) + kr + travel * knob
                        if (hypot(x - kx, y - endY) < kr * 1.3f) { sliding = true; parent.requestDisallowInterceptTouchEvent(true) }
                    } else {
                        if (hypot(x - colX[0], y - endY) < btnR * 1.1f) pressed = 8
                        else if (hypot(x - colX[2], y - endY) < btnR * 1.1f) pressed = 7
                    }
                } else if (a != null) {
                    if (keypadOpen) {
                        val k = keys.hit(x, y)
                        if (k >= 0) {
                            keys.down = k; keys.press[k] = 1f; typed.append(Keys.digits[k])
                            a.playDtmfTone(Keys.digits[k][0]); performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        } else if (hypot(x - width / 2f, y - endY) < btnR * 1.1f) pressed = 6
                        else if (hypot(x - colX[2], y - endY) < btnR) pressed = 11
                    } else {
                        pressed = hitGrid(x, y)
                        if (pressed == 1) pressed = -1
                        if (pressed == 2) { muteHeld = false; postDelayed(holdRun, 500) }
                    }
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (sliding) {
                val l = T.dp(32); val kr = T.dp(38) - T.dp(5)
                val travel = width - T.dp(64) - kr * 2 - T.dp(10)
                knob = ((x - l - T.dp(5) - kr) / travel).coerceIn(0f, 1f); invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(holdRun)
                val up = e.actionMasked == MotionEvent.ACTION_UP
                if (keys.down >= 0) { a?.stopDtmfTone(); val k = keys.down; keys.down = -1; fadeKey(k) }
                if (sliding) {
                    sliding = false
                    if (knob > 0.85f && up) { knob = 1f; performHapticFeedback(HapticFeedbackConstants.CONFIRM); Calls.answer() }
                    else springKnob()
                }
                val p = pressed; pressed = -1
                if (up && p >= 0) act(p, ring, a)
                invalidate()
            }
        }
        return true
    }

    private fun fadeKey(k: Int) {
        val r = object : Runnable { override fun run() { keys.press[k] = max(0f, keys.press[k] - 0.1f); invalidate(); if (keys.press[k] > 0f) postOnAnimation(this) } }
        postOnAnimation(r)
    }

    private fun springKnob() {
        val from = knob
        android.animation.ValueAnimator.ofFloat(from, 0f).setDuration(300).apply {
            interpolator = android.view.animation.OvershootInterpolator(1.4f)
            addUpdateListener { knob = max(0f, it.animatedValue as Float); invalidate() }
            start()
        }
    }

    private fun act(p: Int, ring: Call?, a: Call?) {
        val root = act.root
        when (p) {
            0 -> if (Calls.hasBluetooth()) audioMenu() else Calls.toggleSpeaker()
            2 -> if (!muteHeld) Calls.setMuted(!Calls.muted)
            3 -> moreMenu()
            5 -> { keypadOpen = true; typed.setLength(0) }
            6 -> { performHapticFeedback(HapticFeedbackConstants.CONFIRM); Calls.hangup() }
            7 -> { performHapticFeedback(HapticFeedbackConstants.CONFIRM); Calls.answer() }
            8 -> Calls.decline()
            9 -> {
                val r = ring ?: return
                val w = Calls.whoOf(r); val n = Calls.number(r)
                Popup.menu(root, null, colX[0], rowY[0], listOf(
                    MenuItem("In 1 hour", Icons.CLOCK) { Reminders.add(act, n, w.name, System.currentTimeMillis() + 3600_000L); Calls.decline(r) },
                    MenuItem("Tonight", Icons.CLOCK) {
                        val k = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 19); set(java.util.Calendar.MINUTE, 0) }
                        if (k.timeInMillis < System.currentTimeMillis()) k.add(java.util.Calendar.DAY_OF_YEAR, 1)
                        Reminders.add(act, n, w.name, k.timeInMillis); Calls.decline(r)
                    },
                ), "Remind me to call")
            }
            10 -> {
                val r = ring ?: return
                val items = ArrayList<MenuItem>()
                for (s in Prefs.replies(act)) items.add(MenuItem(s) { Calls.declineWithText(s, r) })
                items.add(MenuItem("Custom…", separatorBefore = true) { TextPrompt.show(root, "Message", "") { t -> if (t.isNotBlank()) Calls.declineWithText(t, r) } })
                Popup.menu(root, null, colX[2], rowY[0], items, "Reply with a message")
            }
            11 -> closeKeypad()
            12 -> Calls.endAndAccept()
            13 -> Calls.answer()
            14 -> Calls.decline()
        }
        invalidate()
    }

    private fun audioMenu() {
        val items = Calls.endpoints.map { ep ->
            val icon = when (ep.endpointType) { CallEndpoint.TYPE_SPEAKER -> Icons.SPEAKER; CallEndpoint.TYPE_BLUETOOTH -> Icons.BLUETOOTH; else -> Icons.HANDSET }
            val name = when (ep.endpointType) { CallEndpoint.TYPE_EARPIECE -> "Phone"; CallEndpoint.TYPE_SPEAKER -> "Speaker"; CallEndpoint.TYPE_WIRED_HEADSET -> "Headphones"; else -> ep.endpointName.toString() }
            MenuItem(name, icon, checked = ep == Calls.endpoint) { Calls.route(ep) }
        }
        Popup.menu(act.root, null, colX[0], rowY[0] + btnR, items)
    }

    private fun moreMenu() {
        val a = Calls.active() ?: return
        val held = Calls.state(a) == Call.STATE_HOLDING
        val items = ArrayList<MenuItem>()
        items.add(MenuItem(if (held) "Resume" else "Hold", Icons.PAUSE, enabled = Calls.canHold() || held) { Calls.hold() })
        items.add(MenuItem("Add Call", Icons.PLUS) {
            try { act.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL).setClass(act, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        })
        if (Calls.held() != null) items.add(MenuItem("Swap", Icons.SWAP) { Calls.swap() })
        if (Calls.canMerge()) items.add(MenuItem("Merge Calls", Icons.MERGE) { Calls.merge() })
        items.add(MenuItem("Hold Assist", Icons.CLOCK, enabled = false) {})
        Popup.menu(act.root, null, colX[0], rowY[1] + btnR, items)
    }
}
