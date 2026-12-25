package app.ringline

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.provider.Settings
import android.provider.VoicemailContract
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.widget.Toast
import java.util.Calendar

/** Voicemail playback inside an expanded Calls row. */
object Voicemail {
    private var player: MediaPlayer? = null
    private var uri: String? = null
    private var owner: CallsList? = null
    var speaker = false
    private val tick = object : Runnable {
        override fun run() { owner?.invalidate(); if (player?.isPlaying == true) Bg.main.postDelayed(this, 250) }
    }
    private val barP = T.fillPaint(0); private val p = T.text(13f, T.regular)
    private val btnP = T.text(15f, T.regular)

    fun stop() { player?.release(); player = null; uri = null; Bg.main.removeCallbacks(tick); owner?.invalidate() }

    fun drawPlayer(c: Canvas, v: CallsList, row: Int, top: Float, w: Float) {
        val d = Repo.calls
        val playing = uri == d.voicemail[row] && player?.isPlaying == true
        val mp = if (uri == d.voicemail[row]) player else null
        val dur = (mp?.duration ?: (d.duration[row] * 1000)).coerceAtLeast(1)
        val pos = mp?.currentPosition ?: 0
        val l = T.dp(72); val r = w - T.dp(16)
        // Transcript, if the carrier gave one
        val tr = d.transcript[row]
        p.color = T.label2
        if (!tr.isNullOrBlank()) c.drawText(if (p.measureText(tr) > r - l) tr.substring(0, p.breakText(tr, true, r - l - T.dp(12), null)) + "…" else tr, l, top + T.dp(6), p)
        // Progress
        val by = top + T.dp(30)
        barP.color = T.fill; c.drawRoundRect(l, by - T.dp(2), r, by + T.dp(2), T.dp(2), T.dp(2), barP)
        val x = l + (r - l) * pos / dur
        barP.color = T.label2; c.drawRoundRect(l, by - T.dp(2), x, by + T.dp(2), T.dp(2), T.dp(2), barP)
        c.drawCircle(x, by, T.dp(6), barP)
        p.color = T.label2
        c.drawText(Fmt.duration(pos / 1000), l, by + T.dp(22), p)
        val rem = "-" + Fmt.duration((dur - pos) / 1000)
        c.drawText(rem, r - p.measureText(rem), by + T.dp(22), p)
        // Buttons: play, speaker | call back, delete
        val cy = top + T.dp(84)
        Icons.draw(c, if (playing) Icons.PAUSE else Icons.PLAY, l + T.dp(14), cy, T.dp(26), T.blue)
        Icons.draw(c, Icons.SPEAKER, l + T.dp(64), cy, T.dp(24), if (speaker) T.blue else T.label2)
        btnP.color = T.blue; c.drawText("Call Back", w - T.dp(170), cy + T.dp(5), btnP)
        Icons.draw(c, Icons.TRASH, w - T.dp(34), cy, T.dp(22), T.red)
        owner = v
    }

    fun tapPlayer(v: CallsList, main: MainActivity, row: Int, x: Float, y: Float, w: Float) {
        val d = Repo.calls
        val l = T.dp(72)
        if (y < T.dp(52)) {
            // Seek
            val mp = player ?: return
            if (uri != d.voicemail[row]) return
            val f = ((x - l) / (w - T.dp(16) - l)).coerceIn(0f, 1f)
            mp.seekTo((mp.duration * f).toInt()); v.invalidate(); return
        }
        when {
            x < l + T.dp(40) -> toggle(main, v, d.voicemail[row])
            x < l + T.dp(90) -> { speaker = !speaker; route(main); v.invalidate() }
            x > w - T.dp(60) -> { delete(main, d.voicemail[row]); Repo.deleteCalls(main, d.ids[row]); stop() }
            x > w - T.dp(180) -> Act.call(main, d.number[row])
        }
    }

    private fun route(c: Context) {
        val am = c.getSystemService(android.media.AudioManager::class.java) ?: return
        val dev = am.availableCommunicationDevices.firstOrNull {
            it.type == (if (speaker) android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)
        }
        if (dev != null) am.setCommunicationDevice(dev)
        if (player == null) am.clearCommunicationDevice()
    }

    private fun toggle(c: Context, v: CallsList, u: String?) {
        if (u == null) { Toast.makeText(c, "This voicemail has no audio on the phone.", Toast.LENGTH_SHORT).show(); return }
        val mp = player
        if (mp != null && uri == u) {
            if (mp.isPlaying) mp.pause() else { mp.start(); Bg.main.post(tick) }
            v.invalidate(); return
        }
        stop()
        try {
            val n = MediaPlayer()
            n.setAudioAttributes(AudioAttributes.Builder().setUsage(if (speaker) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            n.setDataSource(c, Uri.parse(u))
            n.setOnCompletionListener { v.invalidate() }
            n.prepare(); n.start()
            player = n; uri = u; owner = v
            Bg.main.post(tick)
        } catch (_: Exception) { Toast.makeText(c, "Could not play this voicemail.", Toast.LENGTH_SHORT).show() }
        v.invalidate()
    }

    fun markRead(c: Context, u: String?) {
        if (u == null) return
        Bg.run { try { val cv = ContentValues(); cv.put(VoicemailContract.Voicemails.IS_READ, 1); c.contentResolver.update(Uri.parse(u), cv, null, null) } catch (_: Exception) {} }
    }

    fun delete(c: Context, u: String?) {
        if (u == null) return
        Bg.run {
            try {
                // Mark deleted so the carrier copy can be removed on the next sync, as the platform expects.
                val cv = ContentValues(); cv.put(VoicemailContract.Voicemails.DELETED, 1)
                c.contentResolver.update(Uri.parse(u), cv, null, null)
            } catch (_: Exception) {}
        }
    }

    fun openSettings(main: MainActivity) {
        val tm = main.getSystemService(TelephonyManager::class.java)
        val i = Intent(TelephonyManager.ACTION_CONFIGURE_VOICEMAIL)
        try { main.startActivity(i); return } catch (_: Exception) {}
        val num = try { main.getSystemService(TelecomManager::class.java)?.getVoiceMailNumber(null) } catch (_: Exception) { null } ?: tm?.voiceMailNumber
        if (num.isNullOrEmpty()) Toast.makeText(main, "Your carrier did not give a voicemail number. Greetings are set up by calling voicemail.", Toast.LENGTH_LONG).show()
        else findRootOf(main)?.let { r ->
            Popup.alert(r, "Voicemail Greeting", "Your carrier sets greetings by phone. Call voicemail to record one.", listOf(
                MenuItem("Cancel") {}, MenuItem("Call Voicemail") { Act.call(main, num) }))
        }
    }

    fun callVoicemail(main: MainActivity) {
        val num = try { main.getSystemService(TelecomManager::class.java)?.getVoiceMailNumber(null) } catch (_: Exception) { null }
        if (num.isNullOrEmpty()) Toast.makeText(main, "No voicemail number is set for this line.", Toast.LENGTH_LONG).show()
        else Act.call(main, num)
    }

    private fun findRootOf(m: MainActivity) = m.root
}

/** Remind Me: a note at the top of Calls and a notification when it is due. */
object Reminders {
    fun ask(main: android.app.Activity, root: RootFrame, number: String, name: String) {
        val now = Calendar.getInstance()
        val tonight = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 19); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }
        val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }
        val items = ArrayList<MenuItem>()
        items.add(MenuItem("In 1 hour", Icons.CLOCK) { add(main, number, name, now.timeInMillis + 3600_000L) })
        if (tonight.after(now)) items.add(MenuItem("Tonight", Icons.CLOCK) { add(main, number, name, tonight.timeInMillis) })
        items.add(MenuItem("Tomorrow", Icons.CLOCK) { add(main, number, name, tomorrow.timeInMillis) })
        items.add(MenuItem("In 15 minutes", Icons.CLOCK) { add(main, number, name, now.timeInMillis + 900_000L) })
        Popup.menu(root, null, root.usableWidth() / 2f, root.usableHeight() / 2.5f, items, "Remind me to call $name")
    }

    fun add(c: Context, number: String, name: String, at: Long) {
        val l = ArrayList(Store.reminders(c))
        val id = System.currentTimeMillis()
        l.add(Store.Reminder(id, number, name, at))
        Store.saveReminders(c, l)
        schedule(c, id, at)
        Repo.reload(); notifyLists()
        Toast.makeText(c, "Reminder set", Toast.LENGTH_SHORT).show()
    }

    fun done(c: Context, id: Long) {
        Store.saveReminders(c, Store.reminders(c).filter { it.id != id })
        c.getSystemService(NotificationManager::class.java)?.cancel(id.toInt())
        c.getSystemService(AlarmManager::class.java)?.cancel(pi(c, id))
        notifyLists()
    }

    private fun notifyLists() { MainActivity.current?.calls?.list?.rebuild() }

    private fun pi(c: Context, id: Long) = PendingIntent.getBroadcast(c, id.toInt(),
        Intent(c, ActionReceiver::class.java).setAction(ActionReceiver.REMIND).putExtra("id", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun schedule(c: Context, id: Long, at: Long) {
        c.getSystemService(AlarmManager::class.java)?.setWindow(AlarmManager.RTC_WAKEUP, at, 60_000L, pi(c, id))
    }
}

/** Settings reached from Edit and from Manage Filtering. */
class SettingsScreen(c: Context, main: MainActivity) : CellScreen(c, main, "Settings") {
    init { build() }

    override fun shown() { build() }

    private fun build() {
        val rm = context.getSystemService(RoleManager::class.java)
        val isDefault = rm?.isRoleHeld(RoleManager.ROLE_DIALER) == true
        val cells = ArrayList<Cell>()
        cells.add(Cell(Cell.GAP))
        cells.add(Cell(Cell.PLAIN, "Default Phone app", if (isDefault) "This app" else "Another app", tap = { main.requestRole(true) }))
        cells.add(Cell(Cell.FOOTER, detail = if (isDefault) "This app shows incoming and ongoing calls. To go back, choose another Phone app in Settings › Apps › Default apps."
            else "Make this the default Phone app to see your calls and to answer them here."))
        cells.add(Cell(Cell.GAP))
        cells.add(Cell(Cell.TOGGLE, "Silence Unknown Callers", on = Prefs.silenceUnknown(context), tap = {
            Prefs.setSilenceUnknown(context, !Prefs.silenceUnknown(context)); build()
        }))
        cells.add(Cell(Cell.FOOTER, detail = "Calls from numbers that are not in your contacts go straight to voicemail and show in the Unknown Callers filter."))
        cells.add(Cell(Cell.GAP))
        cells.add(Cell(Cell.NAV, "Blocked Contacts", tap = {
            try { main.startActivity(context.getSystemService(TelecomManager::class.java)!!.createManageBlockedNumbersIntent()) } catch (_: Exception) {}
        }))
        cells.add(Cell(Cell.NAV, "Respond with Text", tap = { main.push(RepliesScreen(context, main)) }))
        cells.add(Cell(Cell.NAV, "Call Voicemail", tap = { Voicemail.callVoicemail(main) }))
        cells.add(Cell(Cell.NAV, "Calling Accounts", tap = {
            try { main.startActivity(Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS)) } catch (_: Exception) {}
        }))
        cells.add(Cell(Cell.GAP))
        cells.add(Cell(Cell.HEADER, "Appearance"))
        val ap = Prefs.appearance(context)
        for ((i, n) in listOf("Automatic", "Light", "Dark").withIndex()) cells.add(Cell(Cell.CHECK, n, on = ap == i, tap = { if (ap != i) Prefs.setAppearance(context, i) }))
        cells.add(Cell(Cell.FOOTER, detail = "Automatic follows the phone's dark theme setting. The call screen is always dark."))
        cells.add(Cell(Cell.GAP))
        cells.add(Cell(Cell.TOGGLE, "Frosted Glass", on = T.glassOn, tap = {
            Prefs.setGlass(context, !T.glassOn); T.init(context); main.root.invalidate(); main.invalidateAll(); build()
        }))
        cells.add(Cell(Cell.FOOTER, detail = "Bars and menus blur what is behind them. Turn this off to draw plain bars and save a little power."))
        cells.add(Cell(Cell.GAP))
        cells.add(Cell(Cell.NAV, "Notifications", tap = {
            try { main.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) } catch (_: Exception) {}
        }))
        cells.add(Cell(Cell.FOOTER, detail = "An independent app. Not made by or connected with Apple. It sends nothing over the internet."))
        list.setData(cells)
    }
}

class RepliesScreen(c: Context, main: MainActivity) : CellScreen(c, main, "Respond with Text") {
    init { build() }
    private fun build() {
        val cells = ArrayList<Cell>()
        cells.add(Cell(Cell.GAP))
        val r = Prefs.replies(context)
        for ((i, s) in r.withIndex()) cells.add(Cell(Cell.PLAIN, s, tap = { edit(i, s) }))
        cells.add(Cell(Cell.FOOTER, detail = "Tap a reply to change it. These are offered when you decline a call with a message."))
        cells.add(Cell(Cell.GAP))
        cells.add(Cell(Cell.ACTION, "Reset to Defaults", tap = { Prefs.setReplies(context, Prefs.DEFAULT_REPLIES); build() }))
        list.setData(cells)
    }
    private fun edit(i: Int, s: String) {
        TextPrompt.show(main.root, "Reply", s) { t ->
            val l = ArrayList(Prefs.replies(context)); if (t.isBlank()) l.removeAt(i) else l[i] = t.trim()
            Prefs.setReplies(context, l); build()
        }
    }
}

/** A small prompt with one text field, drawn in the window. */
object TextPrompt {
    fun show(root: RootFrame, title: String, initial: String, done: (String) -> Unit) {
        val c = root.context
        val box = GlassPanel(c).apply { radius = T.dp(14) }
        val col = android.widget.LinearLayout(c).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(T.dpi(16), T.dpi(16), T.dpi(16), T.dpi(8)) }
        val tv = android.widget.TextView(c).apply { text = title; textSize = 17f; setTextColor(T.label); typeface = T.semibold; gravity = android.view.Gravity.CENTER }
        val et = android.widget.EditText(c).apply { setText(initial); textSize = 16f; setTextColor(T.label); setSelection(initial.length); isSingleLine = false; maxLines = 4 }
        val row = android.widget.LinearLayout(c).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        val scrim = android.view.View(c).apply { setBackgroundColor(0x40000000); isClickable = true }
        fun close() { root.removeView(scrim); root.removeView(box); c.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(et.windowToken, 0) }
        fun btn(s: String, bold: Boolean, go: () -> Unit) = android.widget.TextView(c).apply {
            text = s; textSize = 17f; setTextColor(T.blue); gravity = android.view.Gravity.CENTER; if (bold) typeface = T.semibold
            setPadding(0, T.dpi(12), 0, T.dpi(12)); setOnClickListener { go() }
        }
        row.addView(btn("Cancel", false) { close() }, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(btn("Save", true) { close(); done(et.text.toString()) }, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(tv); col.addView(et); col.addView(row)
        box.addView(col)
        val w = minOf(T.dpi(300), root.usableWidth() - T.dpi(48))
        root.addView(scrim, android.widget.FrameLayout.LayoutParams(-1, -1))
        root.addView(box, android.widget.FrameLayout.LayoutParams(w, -2, android.view.Gravity.CENTER_HORIZONTAL).apply { topMargin = Ins.top + T.dpi(120) })
        et.requestFocus()
        et.post { c.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.showSoftInput(et, 0) }
    }
}
