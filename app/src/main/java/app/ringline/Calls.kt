package app.ringline

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.OutcomeReceiver
import android.os.PowerManager
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.CallScreeningService
import android.telecom.InCallService
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.graphics.drawable.Icon

/** Caller details found from the contacts, by number. */
class Who(val name: String, val label: String, val photo: String?, val known: Boolean)

/** Every call Telecom has given us, and the audio state. One list, shared by the service and the screen. */
object Calls {
    val list = ArrayList<Call>()
    var service: PhoneInCallService? = null
    private val listeners = ArrayList<() -> Unit>()
    var muted = false; private set
    var endpoint: CallEndpoint? = null; private set
    var endpoints: List<CallEndpoint> = emptyList(); private set
    private val who = HashMap<String, Who>()
    var ended: Call? = null; private set
    var endedWho: Who? = null; private set
    var endedAt = 0L; private set
    private var prox: PowerManager.WakeLock? = null

    fun listen(l: () -> Unit) { if (!listeners.contains(l)) listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    fun changed() {
        service?.let { Notifier.update(it); proximity(it) }
        for (l in listeners.toList()) l()
    }

    private val cb = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            if (state == Call.STATE_DISCONNECTED) { ended = call; endedWho = whoOf(call); endedAt = System.currentTimeMillis() }
            changed()
        }
        override fun onDetailsChanged(call: Call, details: Call.Details) { changed() }
        override fun onChildrenChanged(call: Call, children: MutableList<Call>) { changed() }
        override fun onConferenceableCallsChanged(call: Call, c: MutableList<Call>) { changed() }
    }

    fun add(c: Call) { list.add(c); c.registerCallback(cb); lookup(c); changed() }
    fun remove(c: Call) {
        c.unregisterCallback(cb); list.remove(c)
        if (ended == null || ended === c) { ended = c; endedWho = whoOf(c); endedAt = System.currentTimeMillis() }
        changed()
    }

    fun state(c: Call): Int = c.details.state
    fun ringing(): Call? = list.firstOrNull { state(it) == Call.STATE_RINGING || state(it) == Call.STATE_SIMULATED_RINGING }
    /** The call on screen: dialling or active first, then held. Conference children are left out. */
    fun active(): Call? = top().firstOrNull { val s = state(it); s == Call.STATE_ACTIVE || s == Call.STATE_DIALING || s == Call.STATE_CONNECTING || s == Call.STATE_PULLING_CALL || s == Call.STATE_SELECT_PHONE_ACCOUNT || s == Call.STATE_NEW }
        ?: top().firstOrNull { state(it) == Call.STATE_HOLDING }
    fun held(): Call? { val a = active(); return top().firstOrNull { it !== a && state(it) == Call.STATE_HOLDING } }
    fun top(): List<Call> = list.filter { it.parent == null && state(it) != Call.STATE_DISCONNECTED && state(it) != Call.STATE_RINGING && state(it) != Call.STATE_SIMULATED_RINGING }
    fun live() = list.any { state(it) != Call.STATE_DISCONNECTED }

    fun number(c: Call): String = c.details.handle?.schemeSpecificPart ?: ""

    fun whoOf(c: Call): Who {
        if (c.details.hasProperty(Call.Details.PROPERTY_CONFERENCE)) return Who("Conference", "${c.children.size} people", null, true)
        val n = number(c)
        who[n]?.let { return it }
        val tn = c.details.contactDisplayName
        if (!tn.isNullOrEmpty()) return Who(tn, "", null, true)
        val cn = c.details.callerDisplayName
        val pres = c.details.handlePresentation
        return when {
            pres == TelecomManager.PRESENTATION_RESTRICTED -> Who("No Caller ID", "", null, false)
            n.isEmpty() -> Who(if (!cn.isNullOrEmpty()) cn else "Unknown", "", null, false)
            !cn.isNullOrEmpty() -> Who(cn, Num.format(n), null, false)
            else -> Who(Num.format(n).ifEmpty { n }, "", null, false)
        }
    }

    private fun lookup(c: Call) {
        val n = number(c); if (n.isEmpty() || who.containsKey(n)) return
        val ctx = service ?: return
        Bg.run {
            var w: Who? = null
            try {
                ctx.contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(n)),
                    arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup.TYPE, ContactsContract.PhoneLookup.LABEL, ContactsContract.PhoneLookup.PHOTO_URI),
                    null, null, null)?.use { cu ->
                    if (cu.moveToFirst()) w = Who(cu.getString(0) ?: n,
                        ContactsContract.CommonDataKinds.Phone.getTypeLabel(ctx.resources, cu.getInt(1), cu.getString(2)).toString().lowercase(), cu.getString(3), true)
                }
            } catch (_: Exception) {}
            Bg.ui { w?.let { who[n] = it; changed() } }
        }
    }

    fun knownNumber(ctx: Context, n: String): Boolean = try {
        ctx.contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(n)),
            arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)?.use { it.count > 0 } ?: false
    } catch (_: Exception) { false }

    // ---- Audio ----
    fun onEndpoint(e: CallEndpoint) { endpoint = e; changed() }
    fun onEndpoints(l: List<CallEndpoint>) { endpoints = l; changed() }
    fun onMute(m: Boolean) { muted = m; changed() }
    fun setMuted(m: Boolean) { service?.setMuted(m) }
    fun route(e: CallEndpoint) {
        val s = service ?: return
        s.requestCallEndpointChange(e, s.mainExecutor, object : OutcomeReceiver<Void, CallEndpointException> {
            override fun onResult(r: Void?) {}
            override fun onError(err: CallEndpointException) {}
        })
    }
    fun onSpeaker() = endpoint?.endpointType == CallEndpoint.TYPE_SPEAKER
    fun onBluetooth() = endpoint?.endpointType == CallEndpoint.TYPE_BLUETOOTH
    fun hasBluetooth() = endpoints.any { it.endpointType == CallEndpoint.TYPE_BLUETOOTH }
    fun toggleSpeaker() {
        val want = if (onSpeaker()) endpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_WIRED_HEADSET } ?: endpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_EARPIECE }
        else endpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_SPEAKER }
        want?.let { route(it) }
    }

    private fun proximity(ctx: Context) {
        val a = active()
        val need = a != null && state(a) != Call.STATE_HOLDING && ringing() == null &&
            (endpoint == null || endpoint?.endpointType == CallEndpoint.TYPE_EARPIECE)
        if (need) {
            if (prox == null) {
                val pm = ctx.getSystemService(PowerManager::class.java)
                if (pm != null && pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK))
                    prox = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "ringline:proximity")
            }
            prox?.let { if (!it.isHeld) it.acquire(4 * 3600_000L) }
        } else prox?.let { if (it.isHeld) it.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) }
    }

    // ---- Actions ----
    fun answer(c: Call? = ringing()) { c?.answer(VideoProfile.STATE_AUDIO_ONLY) }
    fun decline(c: Call? = ringing()) { c?.reject(false, null) }
    fun declineWithText(text: String, c: Call? = ringing()) { c?.reject(true, text) }
    fun hangup(c: Call? = active()) { c?.disconnect() }
    fun endAndAccept() { val r = ringing() ?: return; active()?.disconnect(); r.answer(VideoProfile.STATE_AUDIO_ONLY) }
    fun hold() { val a = active() ?: return; if (state(a) == Call.STATE_HOLDING) a.unhold() else a.hold() }
    fun swap() { held()?.unhold() }
    fun merge() {
        val a = active() ?: return
        val other = a.conferenceableCalls.firstOrNull() ?: held()
        if (other != null) a.conference(other) else a.mergeConference()
    }
    fun canMerge(): Boolean { val a = active() ?: return false; return a.conferenceableCalls.isNotEmpty() || a.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) }
    fun canHold(): Boolean { val a = active() ?: return false; return a.details.can(Call.Details.CAPABILITY_HOLD) || a.details.can(Call.Details.CAPABILITY_SUPPORT_HOLD) }
}

class PhoneInCallService : InCallService() {
    override fun onCreate() { super.onCreate(); Calls.service = this; T.init(this); Num.init(this); Notifier.channels(this) }
    override fun onDestroy() { if (Calls.service === this) Calls.service = null; super.onDestroy() }

    override fun onCallAdded(call: Call) {
        Calls.add(call)
        val s = call.details.state
        if (s != Call.STATE_RINGING && s != Call.STATE_SIMULATED_RINGING) CallActivity.open(this)
        else if (CallActivity.visible || !getSystemService(KeyguardManager::class.java).isKeyguardLocked && MainActivity.current?.hasWindowFocus() == true) CallActivity.open(this)
    }
    override fun onCallRemoved(call: Call) { Calls.remove(call) }
    override fun onCallEndpointChanged(e: CallEndpoint) { Calls.onEndpoint(e) }
    override fun onAvailableCallEndpointsChanged(l: MutableList<CallEndpoint>) { Calls.onEndpoints(l) }
    override fun onMuteStateChanged(m: Boolean) { Calls.onMute(m) }

    fun foreground(id: Int, n: Notification) {
        try { startForeground(id, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL) }
        catch (_: Exception) { getSystemService(NotificationManager::class.java)?.notify(id, n) }
    }
    fun background() { try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {} }
}

/** The call notification: incoming (with full-screen intent) or ongoing. */
object Notifier {
    const val CH_IN = "incoming"; const val CH_ON = "ongoing"; const val CH_REM = "reminders"; const val CH_QUIET = "incoming_quiet"
    const val ID = 1
    private var shown = 0 // 0 none, 1 incoming, 2 ongoing
    private var shownCall: Call? = null
    private var shownState = -1
    private var shownWho: String? = null
    private var shownVisible = false

    fun channels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CH_QUIET) != null) return
        nm.createNotificationChannel(NotificationChannel(CH_IN, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false) })
        nm.createNotificationChannel(NotificationChannel(CH_ON, "Ongoing calls", NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null); enableVibration(false) })
        nm.createNotificationChannel(NotificationChannel(CH_REM, "Call reminders", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_QUIET, "Incoming calls while the call screen is open", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null); enableVibration(false) })
    }

    private fun pi(c: Context, action: String, rc: Int): PendingIntent =
        PendingIntent.getBroadcast(c, rc, Intent(c, ActionReceiver::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun screen(c: Context, answer: Boolean, rc: Int): PendingIntent =
        PendingIntent.getActivity(c, rc, Intent(c, CallActivity::class.java).putExtra("answer", answer).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun update(s: PhoneInCallService) {
        val r = Calls.ringing(); val a = Calls.active()
        val call = r ?: a
        if (call == null) { if (shown != 0) { s.background(); shown = 0; shownCall = null }; return }
        val w = Calls.whoOf(call)
        val kind = if (r != null) 1 else 2
        val st = Calls.state(call)
        val vis = CallActivity.visible
        if (kind == shown && call === shownCall && st == shownState && w.name == shownWho && vis == shownVisible) return
        shown = kind; shownCall = call; shownState = st; shownWho = w.name; shownVisible = vis
        val person = Person.Builder().setName(w.name).setImportant(true).build()
        val b = Notification.Builder(s, if (kind == 1) (if (vis) CH_QUIET else CH_IN) else CH_ON)
            .setSmallIcon(Icon.createWithResource(s, R.drawable.ic_stat_call))
            .setCategory(Notification.CATEGORY_CALL).setOngoing(true).setOnlyAlertOnce(kind == 2)
            .setContentIntent(screen(s, false, 10))
        if (kind == 1) {
            b.setStyle(Notification.CallStyle.forIncomingCall(person, pi(s, ActionReceiver.DECLINE, 11), screen(s, true, 12)))
            b.setFullScreenIntent(screen(s, false, 13), true)
            b.setContentText("Incoming call")
        } else {
            b.setStyle(Notification.CallStyle.forOngoingCall(person, pi(s, ActionReceiver.HANGUP, 14)))
            val ct = call.details.connectTimeMillis
            if (st == Call.STATE_ACTIVE && ct > 0) { b.setUsesChronometer(true); b.setWhen(ct); b.setShowWhen(true) }
            b.setContentText(when (st) { Call.STATE_HOLDING -> "On hold"; Call.STATE_DIALING, Call.STATE_CONNECTING -> "Calling…"; else -> "Ongoing call" })
        }
        s.foreground(ID, b.build())
    }
}

class ActionReceiver : BroadcastReceiver() {
    companion object {
        const val DECLINE = "app.ringline.DECLINE"; const val HANGUP = "app.ringline.HANGUP"
        const val REMIND = "app.ringline.REMIND"; const val CALLBACK = "app.ringline.CALLBACK"
        const val OPEN_CALLS = "app.ringline.OPEN_CALLS"
    }
    override fun onReceive(c: Context, i: Intent) {
        when (i.action) {
            DECLINE -> Calls.decline()
            HANGUP -> Calls.hangup()
            REMIND -> {
                val id = i.getLongExtra("id", 0)
                val r = Store.reminders(c).firstOrNull { it.id == id } ?: return
                Notifier.channels(c)
                val call = PendingIntent.getBroadcast(c, id.toInt() + 1, Intent(c, ActionReceiver::class.java).setAction(CALLBACK).putExtra("id", id),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                val open = PendingIntent.getActivity(c, id.toInt() + 2, Intent(c, MainActivity::class.java).setAction(OPEN_CALLS), PendingIntent.FLAG_IMMUTABLE)
                val n = Notification.Builder(c, Notifier.CH_REM).setSmallIcon(R.drawable.ic_stat_call)
                    .setContentTitle("Call ${r.name}").setContentText("You asked to be reminded.")
                    .setContentIntent(open).setAutoCancel(true)
                    .addAction(Notification.Action.Builder(Icon.createWithResource(c, R.drawable.ic_stat_call), "Call", call).build())
                    .build()
                c.getSystemService(NotificationManager::class.java)?.notify(id.toInt(), n)
            }
            CALLBACK -> {
                val id = i.getLongExtra("id", 0)
                val r = Store.reminders(c).firstOrNull { it.id == id } ?: return
                Reminders.done(c, id)
                try { c.getSystemService(TelecomManager::class.java)?.placeCall(Uri.fromParts("tel", r.number, null), null) } catch (_: Exception) {}
            }
        }
    }
}

/** Silence Unknown Callers: calls from numbers not in contacts are sent to voicemail without ringing. */
class Screening : CallScreeningService() {
    override fun onScreenCall(d: Call.Details) {
        val allow = CallResponse.Builder().build()
        if (d.callDirection != Call.Details.DIRECTION_INCOMING || !Prefs.silenceUnknown(this)) { respondToCall(d, allow); return }
        val n = d.handle?.schemeSpecificPart
        Thread {
            val known = n != null && Calls.knownNumber(this, n)
            val r = if (known) allow else CallResponse.Builder().setDisallowCall(true).setRejectCall(false)
                .setSkipCallLog(false).setSkipNotification(false).build()
            respondToCall(d, r)
        }.start()
    }
}
