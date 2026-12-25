package app.ringline

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.BlockedNumberContract
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.widget.Toast
import java.util.Calendar
import java.util.Date

/** Things the app does to the outside world. */
object Act {
    fun call(a: Activity, number: String) {
        val n = number.trim()
        if (n.isEmpty()) return
        Prefs.setLastDialed(a, n)
        val tm = a.getSystemService(TelecomManager::class.java)
        if (a.has(Manifest.permission.CALL_PHONE) && tm != null) {
            try { tm.placeCall(Uri.fromParts("tel", n, null), Bundle()); return } catch (_: SecurityException) {}
        }
        // Not allowed to call directly: hand it to whichever app can.
        try { a.startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", n, null))) }
        catch (_: Exception) { Toast.makeText(a, "Calling is not allowed. Make this the default Phone app.", Toast.LENGTH_LONG).show() }
    }

    fun message(a: Activity, number: String) {
        try { a.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))) }
        catch (_: Exception) { Toast.makeText(a, "No messaging app found.", Toast.LENGTH_SHORT).show() }
    }

    fun email(a: Activity, address: String) {
        try { a.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", address, null))) }
        catch (_: Exception) { Toast.makeText(a, "No email app found.", Toast.LENGTH_SHORT).show() }
    }

    fun video(a: Activity, number: String) {
        // There is no video calling on a plain mobile call. Offer whatever app claims tel: video.
        val i = Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null))
            .putExtra(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, 3)
        try { a.startActivity(Intent.createChooser(i, "Video call")) }
        catch (_: Exception) { Toast.makeText(a, "No video calling app found.", Toast.LENGTH_SHORT).show() }
    }

    fun copy(c: Context, s: String) {
        c.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("number", s))
    }

    fun pasteText(c: Context): String? =
        c.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(c)?.toString()

    fun isBlocked(c: Context, number: String): Boolean = try {
        BlockedNumberContract.isBlocked(c, number)
    } catch (_: Exception) { false }

    fun block(c: Context, number: String, on: Boolean) {
        Bg.run {
            try {
                if (on) {
                    val v = ContentValues(); v.put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number)
                    c.contentResolver.insert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, v)
                } else BlockedNumberContract.unblock(c, number)
            } catch (_: Exception) {
                Bg.ui { Toast.makeText(c, "Blocking needs this to be the default Phone app.", Toast.LENGTH_LONG).show() }
            }
        }
    }

    fun share(a: Activity, contactLookup: String) {
        val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, contactLookup)
        val i = Intent(Intent.ACTION_SEND).setType(ContactsContract.Contacts.CONTENT_VCARD_TYPE)
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { a.startActivity(Intent.createChooser(i, "Share Contact")) } catch (_: Exception) {}
    }

    fun addToExisting(a: Activity, number: String) {
        val i = Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE)
            .putExtra(ContactsContract.Intents.Insert.PHONE, number)
        try { a.startActivity(i) } catch (_: Exception) { Toast.makeText(a, "No contacts app found.", Toast.LENGTH_SHORT).show() }
    }
}

/** Dates and durations as the lists show them. */
object Fmt {
    private val cal = Calendar.getInstance()
    private val today = Calendar.getInstance()

    fun rowDate(c: Context, t: Long): String {
        today.timeInMillis = System.currentTimeMillis()
        cal.timeInMillis = t
        val sameYear = cal.get(Calendar.YEAR) == today.get(Calendar.YEAR)
        val dToday = today.get(Calendar.DAY_OF_YEAR); val d = cal.get(Calendar.DAY_OF_YEAR)
        if (sameYear && d == dToday) return DateFormat.getTimeFormat(c).format(Date(t))
        val days = ((startOfDay(today.timeInMillis) - startOfDay(t)) / DateUtils.DAY_IN_MILLIS).toInt()
        if (days == 1) return "Yesterday"
        if (days in 2..6) return DateUtils.formatDateTime(c, t, DateUtils.FORMAT_SHOW_WEEKDAY).substringBefore(',')
        return DateFormat.getDateFormat(c).format(Date(t))
    }

    fun longDate(c: Context, t: Long): String =
        DateUtils.formatDateTime(c, t, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_YEAR)

    fun time(c: Context, t: Long): String = DateFormat.getTimeFormat(c).format(Date(t))

    private fun startOfDay(t: Long): Long {
        val k = Calendar.getInstance(); k.timeInMillis = t
        k.set(Calendar.HOUR_OF_DAY, 0); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0)
        return k.timeInMillis
    }

    fun duration(sec: Int): String {
        val h = sec / 3600; val m = (sec % 3600) / 60; val s = sec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    fun durationWords(sec: Int): String = when {
        sec < 60 -> "$sec second" + (if (sec == 1) "" else "s")
        sec < 3600 -> { val m = sec / 60; "$m minute" + (if (m == 1) "" else "s") }
        else -> { val h = sec / 3600; val m = (sec % 3600) / 60; "$h hour" + (if (h == 1) "" else "s") + (if (m > 0) " $m min" else "") }
    }
}
