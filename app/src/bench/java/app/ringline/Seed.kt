package app.ringline

import android.app.Activity
import android.content.ContentProviderOperation
import android.content.ContentValues
import android.os.Build
import android.provider.CallLog
import android.provider.ContactsContract
import android.widget.Toast
import kotlin.random.Random

/**
 * Bench build only: fills an emulator with generated contacts and calls.
 * Start with: adb shell am start -n <pkg>/.MainActivity --ei seedContacts 5000 --ei seedCalls 3000
 * Refuses to run on a real phone.
 */
object Seed {
    private val first = listOf("Ada", "Ben", "Cleo", "Dev", "Ella", "Finn", "Gia", "Hugo", "Ines", "Jon", "Kai", "Lena", "Milo", "Nora", "Omar", "Pia",
        "Quin", "Rosa", "Sam", "Tara", "Uma", "Vik", "Wren", "Xavi", "Yara", "Zed", "Ana", "Émile", "Søren", "Zoë", "Ali", "Mei")
    private val last = listOf("Abbott", "Baker", "Chen", "Diaz", "Evans", "Fischer", "Garcia", "Hughes", "Ito", "Jones", "Khan", "Lopez", "Meyer", "Nguyen",
        "Okafor", "Patel", "Quinn", "Rossi", "Silva", "Tanaka", "Ueda", "Vargas", "Weber", "Xu", "Young", "Zhang", "Østby", "Ångström", "O'Neil", "")

    fun maybe(a: Activity) {
        val nc = a.intent.getIntExtra("seedContacts", 0); val nl = a.intent.getIntExtra("seedCalls", 0)
        if (nc == 0 && nl == 0) return
        val emu = Build.FINGERPRINT.contains("generic") || Build.HARDWARE.contains("ranchu") || Build.PRODUCT.contains("sdk")
        if (!emu) { Toast.makeText(a, "Test data is for emulators only.", Toast.LENGTH_LONG).show(); return }
        a.intent.removeExtra("seedContacts"); a.intent.removeExtra("seedCalls")
        Thread {
            val rnd = Random(42)
            val numbers = ArrayList<String>()
            var ops = ArrayList<ContentProviderOperation>()
            for (i in 0 until nc) {
                val g = first[rnd.nextInt(first.size)]; val f = last[rnd.nextInt(last.size)]
                val num = "+1 555 ${100 + rnd.nextInt(899)} ${1000 + rnd.nextInt(8999)}"
                numbers.add(num)
                val back = ops.size
                ops.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null).withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null).build())
                ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, back)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, if (i % 97 == 5) "" else g)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, f).build())
                ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, back)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, num)
                    .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, if (i % 3 == 0) ContactsContract.CommonDataKinds.Phone.TYPE_HOME else ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE).build())
                if (ops.size > 300) { try { a.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops) } catch (_: Exception) {}; ops = ArrayList() }
            }
            if (ops.isNotEmpty()) try { a.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops) } catch (_: Exception) {}
            val now = System.currentTimeMillis()
            val vals = ArrayList<ContentValues>()
            for (i in 0 until nl) {
                val v = ContentValues()
                val known = numbers.isNotEmpty() && rnd.nextInt(10) < 7
                v.put(CallLog.Calls.NUMBER, if (known) numbers[rnd.nextInt(numbers.size)] else "+1 555 ${100 + rnd.nextInt(899)} ${1000 + rnd.nextInt(8999)}")
                v.put(CallLog.Calls.DATE, now - i * 3_600_000L / 3 - rnd.nextLong(600_000))
                val t = when (rnd.nextInt(10)) { 0, 1 -> CallLog.Calls.MISSED_TYPE; 2, 3, 4, 5 -> CallLog.Calls.OUTGOING_TYPE; else -> CallLog.Calls.INCOMING_TYPE }
                v.put(CallLog.Calls.TYPE, t)
                v.put(CallLog.Calls.DURATION, if (t == CallLog.Calls.MISSED_TYPE) 0 else rnd.nextInt(1800))
                v.put(CallLog.Calls.NEW, 0)
                vals.add(v)
            }
            try { a.contentResolver.bulkInsert(CallLog.Calls.CONTENT_URI, vals.toTypedArray()) } catch (e: Exception) { android.util.Log.e("Seed", "calls", e) }
            a.runOnUiThread { Toast.makeText(a, "Added $nc contacts and $nl calls.", Toast.LENGTH_SHORT).show(); Repo.reload() }
        }.start()
    }
}
