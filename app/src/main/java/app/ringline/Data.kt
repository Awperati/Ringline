package app.ringline

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Background work: one low-priority thread that ends when idle. */
object Bg {
    val exec = ThreadPoolExecutor(1, 1, 3, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "bg")
    }.apply { allowCoreThreadTimeOut(true) }
    val main = Handler(Looper.getMainLooper())
    fun run(r: () -> Unit) = exec.execute(r)
    fun ui(r: () -> Unit) { main.post(r) }
}

fun Context.has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

/** Phone numbers reduced to a comparable key: the last 10 digits as a number. */
object Num {
    fun key(n: String?): Long {
        if (n == null) return -1
        var v = 0L; var digits = 0
        for (i in n.length - 1 downTo 0) {
            val ch = n[i]
            if (ch in '0'..'9') {
                if (digits < 10) { v += (ch - '0') * pow10[digits]; digits++ }
            }
        }
        return if (digits < 3) -1 else v + digits * 10_000_000_000L
    }
    private val pow10 = LongArray(11).also { var p = 1L; for (i in 0..10) { it[i] = p; p *= 10 } }
    var iso: String = Locale.getDefault().country
    fun init(c: Context) {
        val tm = c.getSystemService(TelephonyManager::class.java)
        val n = tm?.networkCountryIso
        val s = tm?.simCountryIso
        iso = (if (!n.isNullOrEmpty()) n else if (!s.isNullOrEmpty()) s else Locale.getDefault().country).uppercase(Locale.ROOT)
    }
    fun format(n: String?): String {
        if (n.isNullOrEmpty()) return ""
        return PhoneNumberUtils.formatNumber(n, iso) ?: n
    }
    fun digitsOnly(s: String): String = buildString { for (c in s) if (c in '0'..'9' || c == '+' || c == '*' || c == '#' || c == ',' || c == ';') append(c) }
}

/** All contacts as parallel arrays, sorted as the list shows them. */
class ContactsData(
    val n: Int,
    val id: LongArray,
    val lookup: Array<String>,
    val name: Array<String>,
    val given: Array<String>,
    val family: Array<String>,
    val section: Array<String>,
    val photo: Array<String?>,
    val starred: BooleanArray,
    /** Sorted number keys and the contact index each belongs to. */
    val numKey: LongArray,
    val numContact: IntArray,
    val numType: Array<String>,
    val myName: String?,
    val stamp: Long,
) {
    fun byNumber(number: String?): Int {
        val k = Num.key(number); if (k < 0) return -1
        val i = java.util.Arrays.binarySearch(numKey, k)
        return if (i >= 0) numContact[i] else -1
    }
    fun typeOf(number: String?): String {
        val k = Num.key(number); if (k < 0) return ""
        val i = java.util.Arrays.binarySearch(numKey, k)
        return if (i >= 0) numType[i] else ""
    }
    fun indexOfId(cid: Long): Int { for (i in 0 until n) if (id[i] == cid) return i; return -1 }

    companion object {
        val EMPTY = ContactsData(0, LongArray(0), arrayOf(), arrayOf(), arrayOf(), arrayOf(), arrayOf(), arrayOf(),
            BooleanArray(0), LongArray(0), IntArray(0), arrayOf(), null, 0)
    }
}

/** Call log rows, newest first, already grouped the way the Calls list shows them. */
class CallsData(
    val n: Int,
    val id: LongArray,          // first row id of the group
    val ids: Array<LongArray>,  // all row ids in the group
    val number: Array<String>,
    val date: LongArray,
    val duration: IntArray,
    val type: ByteArray,
    val count: IntArray,
    val cachedName: Array<String>,
    val voicemail: Array<String?>,
    val transcript: Array<String?>,
    val account: Array<String?>,
    val stamp: Long,
) {
    companion object {
        val EMPTY = CallsData(0, LongArray(0), arrayOf(), arrayOf(), LongArray(0), IntArray(0), ByteArray(0), IntArray(0), arrayOf(), arrayOf(), arrayOf(), arrayOf(), 0)
        const val INCOMING = 1; const val OUTGOING = 2; const val MISSED = 3; const val VOICEMAIL = 4
        const val REJECTED = 5; const val BLOCKED = 6; const val ANSWERED_ELSEWHERE = 7
    }
    fun isMissed(i: Int) = type[i].toInt() == MISSED || type[i].toInt() == VOICEMAIL || type[i].toInt() == REJECTED
}

object Repo {
    @Volatile var contacts: ContactsData = ContactsData.EMPTY; private set
    @Volatile var calls: CallsData = CallsData.EMPTY; private set
    private val listeners = ArrayList<() -> Unit>()
    private var app: Context? = null
    private var observing = false
    private var pending = false
    private val reloadRun = Runnable { pending = false; reload() }

    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    private fun fire() { for (l in listeners.toList()) l() }

    fun start(c: Context) {
        val a = c.applicationContext
        if (app == null) {
            app = a
            Num.init(a)
            Bg.run {
                val cc = Cache.readContacts(a); val cl = Cache.readCalls(a)
                Bg.ui {
                    if (contacts.stamp == 0L && cc != null) contacts = cc
                    if (calls.stamp == 0L && cl != null) calls = cl
                    fire()
                }
            }
        }
        observe(a)
        reload()
    }

    private fun observe(a: Context) {
        if (observing) return
        val obs = object : ContentObserver(Bg.main) {
            override fun onChange(selfChange: Boolean) {
                if (!pending) { pending = true; Bg.main.postDelayed(reloadRun, 350) }
            }
        }
        try {
            if (a.has(Manifest.permission.READ_CONTACTS)) {
                a.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, obs)
            }
            if (a.has(Manifest.permission.READ_CALL_LOG)) {
                a.contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, obs)
            }
            observing = a.has(Manifest.permission.READ_CONTACTS) && a.has(Manifest.permission.READ_CALL_LOG)
        } catch (_: SecurityException) {}
    }

    fun reload() {
        val a = app ?: return
        Bg.run {
            val c = try { loadContacts(a) } catch (e: Exception) { android.util.Log.w("ringline", "contacts load failed", e); null }
            val l = try { loadCalls(a) } catch (e: Exception) { android.util.Log.w("ringline", "call log load failed", e); null }
            Bg.ui {
                var changed = false
                if (c != null && c.stamp != contacts.stamp) { contacts = c; changed = true }
                if (l != null && l.stamp != calls.stamp) { calls = l; changed = true }
                if (changed) fire()
            }
            if (c != null) Cache.writeContacts(a, c)
            if (l != null) Cache.writeCalls(a, l)
        }
    }

    private fun q(cr: ContentResolver, uri: Uri, proj: Array<String>, sel: String? = null, args: Array<String>? = null, sort: String? = null): Cursor? =
        try { cr.query(uri, proj, sel, args, sort) } catch (_: SecurityException) { null }

    private fun loadContacts(a: Context): ContactsData? {
        if (!a.has(Manifest.permission.READ_CONTACTS)) return ContactsData.EMPTY
        val cr = a.contentResolver
        val ids = ArrayList<Long>(); val names = ArrayList<String>(); val looks = ArrayList<String>()
        val sects = ArrayList<String>(); val photos = ArrayList<String?>(); val stars = ArrayList<Boolean>()
        val sortKeys = ArrayList<String>()
        q(cr, ContactsContract.Contacts.CONTENT_URI, arrayOf(
            ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.SORT_KEY_ALTERNATIVE,
            ContactsContract.Contacts.PHOTO_THUMBNAIL_URI, ContactsContract.Contacts.STARRED,
            "phonebook_label_alt"),
            null, null, ContactsContract.Contacts.SORT_KEY_ALTERNATIVE + " COLLATE LOCALIZED ASC")?.use { cu ->
            while (cu.moveToNext()) {
                ids.add(cu.getLong(0)); names.add(cu.getString(1) ?: "")
                looks.add(cu.getString(2) ?: ""); sortKeys.add(cu.getString(3) ?: "")
                photos.add(cu.getString(4)); stars.add(cu.getInt(5) != 0)
                var s = cu.getString(6) ?: ""
                if (s.isEmpty() || !s[0].isLetter()) s = "#"
                sects.add(s)
            }
        } ?: return null
        // Move "#" to the end, as on the iPhone.
        val order = (0 until ids.size).sortedWith(compareBy({ if (sects[it] == "#") 1 else 0 }, { it }))
        val n = order.size
        val pos = HashMap<Long, Int>(n * 2)
        val id = LongArray(n); val name = Array(n) { "" }; val look = Array(n) { "" }
        val sec = Array(n) { "" }; val ph = arrayOfNulls<String>(n); val st = BooleanArray(n)
        for ((k, src) in order.withIndex()) {
            id[k] = ids[src]; name[k] = names[src]; look[k] = looks[src]; sec[k] = sects[src]
            ph[k] = photos[src]; st[k] = stars[src]; pos[id[k]] = k
        }
        val given = Array(n) { "" }; val family = Array(n) { "" }
        q(cr, ContactsContract.Data.CONTENT_URI, arrayOf(
            ContactsContract.Data.CONTACT_ID,
            ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME,
            ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME),
            ContactsContract.Data.MIMETYPE + "=?", arrayOf(ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE))?.use { cu ->
            while (cu.moveToNext()) {
                val k = pos[cu.getLong(0)] ?: continue
                if (given[k].isEmpty() && family[k].isEmpty()) {
                    given[k] = cu.getString(1) ?: ""; family[k] = cu.getString(2) ?: ""
                }
            }
        }
        val keys = ArrayList<Long>(); val owners = ArrayList<Int>(); val types = ArrayList<String>()
        val res = a.resources
        q(cr, ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL))?.use { cu ->
            while (cu.moveToNext()) {
                val k = pos[cu.getLong(0)] ?: continue
                val key = Num.key(cu.getString(1)); if (key < 0) continue
                keys.add(key); owners.add(k)
                types.add(ContactsContract.CommonDataKinds.Phone.getTypeLabel(res, cu.getInt(2), cu.getString(3)).toString().lowercase())
            }
        }
        val idx = (0 until keys.size).sortedBy { keys[it] }
        val numKey = LongArray(idx.size) { keys[idx[it]] }
        val numContact = IntArray(idx.size) { owners[idx[it]] }
        val numType = Array(idx.size) { types[idx[it]] }
        var myName: String? = null
        q(cr, ContactsContract.Profile.CONTENT_URI, arrayOf(ContactsContract.Profile.DISPLAY_NAME_PRIMARY))?.use { cu ->
            if (cu.moveToFirst()) myName = cu.getString(0)
        }
        var h = 1125899906842597L
        for (i in 0 until n) { h = 31 * h + id[i]; h = 31 * h + name[i].hashCode(); h = 31 * h + (ph[i]?.hashCode() ?: 0); h = 31 * h + (if (st[i]) 1 else 0) }
        for (i in numKey.indices) h = 31 * h + numKey[i]
        h = 31 * h + (myName?.hashCode() ?: 0)
        if (h == 0L) h = 1
        return ContactsData(n, id, look, name, given, family, sec, ph, st, numKey, numContact, numType, myName, h)
    }

    private fun loadCalls(a: Context): CallsData? {
        if (!a.has(Manifest.permission.READ_CALL_LOG)) return CallsData.EMPTY
        val cr = a.contentResolver
        val rows = ArrayList<LongArray>() // id, date, duration, type
        val nums = ArrayList<String>(); val cn = ArrayList<String>(); val vm = ArrayList<String?>()
        val tr = ArrayList<String?>(); val acc = ArrayList<String?>()
        q(cr, CallLog.Calls.CONTENT_URI, arrayOf(
            CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.DURATION,
            CallLog.Calls.TYPE, CallLog.Calls.CACHED_NAME, CallLog.Calls.VOICEMAIL_URI,
            CallLog.Calls.TRANSCRIPTION, CallLog.Calls.PHONE_ACCOUNT_ID),
            null, null, CallLog.Calls.DATE + " DESC")?.use { cu ->
            while (cu.moveToNext()) {
                rows.add(longArrayOf(cu.getLong(0), cu.getLong(2), cu.getLong(3), cu.getInt(4).toLong()))
                nums.add(cu.getString(1) ?: ""); cn.add(cu.getString(5) ?: "")
                vm.add(cu.getString(6)); tr.add(cu.getString(7)); acc.add(cu.getString(8))
            }
        } ?: return null
        // Group consecutive calls with the same number, the same kind (missed or not) and the same day.
        val starts = ArrayList<Int>()
        val cal = Calendar.getInstance()
        var prevDay = -1L
        for (i in rows.indices) {
            cal.timeInMillis = rows[i][1]
            val day = cal.get(Calendar.YEAR) * 1000L + cal.get(Calendar.DAY_OF_YEAR)
            val t = rows[i][3].toInt()
            val miss = t == CallsData.MISSED || t == CallsData.REJECTED
            var join = false
            if (i > 0 && t != CallsData.VOICEMAIL) {
                val pt = rows[i - 1][3].toInt()
                val pmiss = pt == CallsData.MISSED || pt == CallsData.REJECTED
                join = pt != CallsData.VOICEMAIL && pmiss == miss && day == prevDay && Num.key(nums[i]) == Num.key(nums[i - 1]) && nums[i].isNotEmpty()
            }
            if (!join) starts.add(i)
            prevDay = day
        }
        val n = starts.size
        val id = LongArray(n); val ids = arrayOfNulls<LongArray>(n); val number = Array(n) { "" }
        val date = LongArray(n); val dur = IntArray(n); val type = ByteArray(n); val count = IntArray(n)
        val name = Array(n) { "" }; val vmu = arrayOfNulls<String>(n); val trs = arrayOfNulls<String>(n); val ac = arrayOfNulls<String>(n)
        var h = 1125899906842597L
        for (g in 0 until n) {
            val s = starts[g]; val e = if (g + 1 < n) starts[g + 1] else rows.size
            id[g] = rows[s][0]; ids[g] = LongArray(e - s) { rows[s + it][0] }
            number[g] = nums[s]; date[g] = rows[s][1]; dur[g] = rows[s][2].toInt()
            type[g] = rows[s][3].toByte(); count[g] = e - s; name[g] = cn[s]
            vmu[g] = vm[s]; trs[g] = tr[s]; ac[g] = acc[s]
            h = 31 * h + id[g]; h = 31 * h + count[g]; h = 31 * h + (trs[g]?.hashCode() ?: 0) + name[g].hashCode()
        }
        if (h == 0L) h = 1
        @Suppress("UNCHECKED_CAST")
        return CallsData(n, id, ids as Array<LongArray>, number, date, dur, type, count, name, vmu, trs, ac, h)
    }

    fun deleteCalls(c: Context, rowIds: LongArray) {
        Bg.run {
            try {
                var i = 0
                while (i < rowIds.size) {
                    val end = minOf(rowIds.size, i + 900)
                    val sb = StringBuilder(CallLog.Calls._ID).append(" IN (")
                    for (k in i until end) { if (k > i) sb.append(','); sb.append(rowIds[k]) }
                    sb.append(')')
                    c.contentResolver.delete(CallLog.Calls.CONTENT_URI, sb.toString(), null)
                    i = end
                }
            } catch (_: Exception) {}
        }
    }
}

/** Arrays to a cache file, so the first screen draws at once. Write temp, then rename. */
object Cache {
    private const val V = 3
    private fun writeAtomic(f: File, block: (DataOutputStream) -> Unit) {
        val tmp = File(f.path + ".tmp")
        try {
            DataOutputStream(tmp.outputStream().buffered(65536)).use { block(it) }
            tmp.renameTo(f)
        } catch (_: Exception) { tmp.delete() }
    }
    private fun DataOutputStream.s(v: String?) { if (v == null) writeBoolean(false) else { writeBoolean(true); writeUTF(if (v.length > 20000) v.substring(0, 20000) else v) } }
    private fun DataInputStream.s(): String? = if (readBoolean()) readUTF() else null

    fun writeContacts(c: Context, d: ContactsData) = writeAtomic(File(c.cacheDir, "contacts.bin")) { o ->
        o.writeInt(V); o.writeLong(d.stamp); o.writeInt(d.n)
        for (i in 0 until d.n) {
            o.writeLong(d.id[i]); o.writeUTF(d.lookup[i]); o.writeUTF(d.name[i]); o.writeUTF(d.given[i]); o.writeUTF(d.family[i])
            o.writeUTF(d.section[i]); o.s(d.photo[i]); o.writeBoolean(d.starred[i])
        }
        o.writeInt(d.numKey.size)
        for (i in d.numKey.indices) { o.writeLong(d.numKey[i]); o.writeInt(d.numContact[i]); o.writeUTF(d.numType[i]) }
        o.s(d.myName)
    }

    fun readContacts(c: Context): ContactsData? = try {
        DataInputStream(File(c.cacheDir, "contacts.bin").inputStream().buffered(65536)).use { i ->
            if (i.readInt() != V) return null
            val stamp = i.readLong(); val n = i.readInt()
            val id = LongArray(n); val lk = Array(n) { "" }; val nm = Array(n) { "" }; val gv = Array(n) { "" }; val fm = Array(n) { "" }
            val sc = Array(n) { "" }; val ph = arrayOfNulls<String>(n); val st = BooleanArray(n)
            for (k in 0 until n) {
                id[k] = i.readLong(); lk[k] = i.readUTF(); nm[k] = i.readUTF(); gv[k] = i.readUTF(); fm[k] = i.readUTF()
                sc[k] = i.readUTF(); ph[k] = i.s(); st[k] = i.readBoolean()
            }
            val m = i.readInt()
            val nk = LongArray(m); val nc = IntArray(m); val nt = Array(m) { "" }
            for (k in 0 until m) { nk[k] = i.readLong(); nc[k] = i.readInt(); nt[k] = i.readUTF() }
            ContactsData(n, id, lk, nm, gv, fm, sc, ph, st, nk, nc, nt, i.s(), stamp)
        }
    } catch (_: Exception) { null }

    fun writeCalls(c: Context, d: CallsData) = writeAtomic(File(c.cacheDir, "calls.bin")) { o ->
        o.writeInt(V); o.writeLong(d.stamp); o.writeInt(d.n)
        for (i in 0 until d.n) {
            o.writeLong(d.id[i]); o.writeInt(d.ids[i].size); for (x in d.ids[i]) o.writeLong(x)
            o.writeUTF(d.number[i]); o.writeLong(d.date[i]); o.writeInt(d.duration[i]); o.writeByte(d.type[i].toInt())
            o.writeInt(d.count[i]); o.writeUTF(d.cachedName[i]); o.s(d.voicemail[i]); o.s(d.transcript[i]); o.s(d.account[i])
        }
    }

    fun readCalls(c: Context): CallsData? = try {
        DataInputStream(File(c.cacheDir, "calls.bin").inputStream().buffered(65536)).use { i ->
            if (i.readInt() != V) return null
            val stamp = i.readLong(); val n = i.readInt()
            val id = LongArray(n); val ids = arrayOfNulls<LongArray>(n); val nu = Array(n) { "" }; val dt = LongArray(n)
            val du = IntArray(n); val ty = ByteArray(n); val ct = IntArray(n); val cn = Array(n) { "" }
            val vm = arrayOfNulls<String>(n); val tr = arrayOfNulls<String>(n); val ac = arrayOfNulls<String>(n)
            for (k in 0 until n) {
                id[k] = i.readLong(); val m = i.readInt(); ids[k] = LongArray(m) { i.readLong() }
                nu[k] = i.readUTF(); dt[k] = i.readLong(); du[k] = i.readInt(); ty[k] = i.readByte()
                ct[k] = i.readInt(); cn[k] = i.readUTF(); vm[k] = i.s(); tr[k] = i.s(); ac[k] = i.s()
            }
            @Suppress("UNCHECKED_CAST")
            CallsData(n, id, ids as Array<LongArray>, nu, dt, du, ty, ct, cn, vm, tr, ac, stamp)
        }
    } catch (_: Exception) { null }
}

/** Favourites and reminders: small text files, written atomically. */
object Store {
    class Fav(val contactId: Long, val lookup: String, val method: String, val value: String, val label: String)
    class Reminder(val id: Long, val number: String, val name: String, val at: Long)

    private fun file(c: Context, n: String) = File(c.filesDir, n)
    private fun write(c: Context, n: String, lines: List<String>) {
        val f = file(c, n); val tmp = File(f.path + ".tmp")
        tmp.writeText(lines.joinToString("\n")); tmp.renameTo(f)
    }
    private fun read(c: Context, n: String): List<String> = try { file(c, n).readLines().filter { it.isNotEmpty() } } catch (_: Exception) { emptyList() }
    private fun esc(s: String) = s.replace('\t', ' ').replace('\n', ' ')

    var favs: ArrayList<Fav>? = null; private set
    fun favorites(c: Context): ArrayList<Fav> {
        favs?.let { return it }
        val l = ArrayList<Fav>()
        for (line in read(c, "favorites.txt")) {
            val p = line.split('\t'); if (p.size < 5) continue
            l.add(Fav(p[0].toLongOrNull() ?: continue, p[1], p[2], p[3], p[4]))
        }
        favs = l; return l
    }
    fun saveFavorites(c: Context, l: List<Fav>) {
        favs = ArrayList(l)
        write(c, "favorites.txt", l.map { "${it.contactId}\t${esc(it.lookup)}\t${it.method}\t${esc(it.value)}\t${esc(it.label)}" })
    }
    fun isFavorite(c: Context, contactId: Long) = favorites(c).any { it.contactId == contactId }

    var rems: ArrayList<Reminder>? = null; private set
    fun reminders(c: Context): ArrayList<Reminder> {
        rems?.let { return it }
        val l = ArrayList<Reminder>()
        for (line in read(c, "reminders.txt")) {
            val p = line.split('\t'); if (p.size < 4) continue
            l.add(Reminder(p[0].toLongOrNull() ?: continue, p[1], p[2], p[3].toLongOrNull() ?: continue))
        }
        rems = l; return l
    }
    fun saveReminders(c: Context, l: List<Reminder>) {
        rems = ArrayList(l)
        write(c, "reminders.txt", l.map { "${it.id}\t${esc(it.number)}\t${esc(it.name)}\t${it.at}" })
    }
}
