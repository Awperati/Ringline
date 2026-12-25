package app.ringline

import android.content.Context
import android.graphics.Canvas
import java.util.Locale

/** Results for the bottom search field: calls first, then contacts, then voicemails. */
class SearchList(c: Context, val main: MainActivity) : ScrollList(c) {
    override val title = "Search"
    private var q = ""
    private var calls = IntArray(0); private var contacts = IntArray(0); private var vms = IntArray(0)
    private var allCalls = false; private var allContacts = false; private var allVm = false
    // Row model: kind 0 header, 1 call, 2 contact, 3 voicemail, 4 see all, 5 empty
    private var kind = IntArray(0); private var ref = IntArray(0); private var label = arrayOf<String>()

    private val headP = T.text(20f, T.bold)
    private val nameP = T.text(17f, T.semibold)
    private val subP = T.text(15f, T.regular, T.label2)
    private val linkP = T.text(15f, T.regular, T.blue)
    private val emptyP = T.text(17f, T.regular, T.label2)
    private val rowH = T.dp(60)

    fun query(s: String) {
        q = s.trim().lowercase(Locale.getDefault())
        allCalls = false; allContacts = false; allVm = false
        compute()
    }

    private fun compute() {
        val d = Repo.calls; val cd = Repo.contacts
        val digits = q.filter { it.isDigit() }
        fun matchNum(n: String) = digits.length >= 2 && n.filter { it.isDigit() }.contains(digits)
        val cl = ArrayList<Int>(); val ct = ArrayList<Int>(); val vm = ArrayList<Int>()
        if (q.isNotEmpty()) {
            for (i in 0 until d.n) {
                val ci = cd.byNumber(d.number[i])
                val name = (if (ci >= 0) cd.name[ci] else d.cachedName[i]).lowercase()
                val hit = name.contains(q) || matchNum(d.number[i])
                if (d.type[i].toInt() == CallsData.VOICEMAIL) { if (hit || (d.transcript[i]?.lowercase()?.contains(q) == true)) vm.add(i) }
                else if (hit) cl.add(i)
            }
            for (i in 0 until cd.n) if (cd.name[i].lowercase().split(' ').any { it.startsWith(q) } || cd.name[i].lowercase().startsWith(q)) ct.add(i)
            if (digits.length >= 2) for (k in cd.numKey.indices) { /* number matches handled through calls */ }
        }
        calls = cl.toIntArray(); contacts = ct.toIntArray(); vms = vm.toIntArray()
        val k = ArrayList<Int>(); val r = ArrayList<Int>(); val lb = ArrayList<String>()
        fun section(title: String, items: IntArray, type: Int, all: Boolean, seeAll: Int) {
            if (items.isEmpty()) return
            k.add(0); r.add(0); lb.add(title)
            val n = if (all) items.size else minOf(5, items.size)
            for (i in 0 until n) { k.add(type); r.add(items[i]); lb.add("") }
            if (!all && items.size > 5) { k.add(4); r.add(seeAll); lb.add("See All") }
        }
        section("Calls", calls, 1, allCalls, 1)
        section("Contacts", contacts, 2, allContacts, 2)
        section("Voicemail", vms, 3, allVm, 3)
        if (k.isEmpty()) { k.add(5); r.add(0); lb.add(if (q.isEmpty()) "Search calls, contacts and voicemail" else "No Results") }
        kind = k.toIntArray(); ref = r.toIntArray(); label = lb.toTypedArray()
        dataChanged(); scrollTo(0f)
    }

    override fun bottomSpace(): Float = Ins.tabBarSpace() + Ins.ime

    override fun measureRows(): Float {
        rowCount = kind.size; rowTop = FloatArray(rowCount)
        var y = 0f
        for (i in 0 until rowCount) { rowTop[i] = y; y += when (kind[i]) { 0 -> T.dp(44); 4 -> T.dp(44); 5 -> T.dp(120); else -> rowH } }
        return y
    }
    override fun rowPressable(i: Int) = kind[i] in 1..4

    override fun drawRow(c: Canvas, i: Int, top: Float, bottom: Float) {
        drawPressed(c, i, top, bottom)
        val mid = (top + bottom) / 2f
        val d = Repo.calls; val cd = Repo.contacts
        when (kind[i]) {
            0 -> c.drawText(label[i], T.dp(16), bottom - T.dp(10), headP)
            4 -> c.drawText(label[i], T.dp(16), mid - (linkP.ascent() + linkP.descent()) / 2f, linkP)
            5 -> c.drawText(label[i], (width - emptyP.measureText(label[i])) / 2f, top + T.dp(60), emptyP)
            1, 3 -> {
                val r = ref[i]; val ci = cd.byNumber(d.number[r])
                Avatars.draw(c, T.dp(38), mid, T.dp(22), if (ci >= 0) cd.photo[ci] else null, if (ci >= 0) Avatars.initials(cd.given[ci], cd.family[ci], cd.name[ci]) else "", this)
                nameP.color = if (d.isMissed(r)) T.red else T.label
                val nm = if (ci >= 0) cd.name[ci] else if (d.cachedName[r].isNotEmpty()) d.cachedName[r] else Num.format(d.number[r])
                c.drawText(ellipsize(nameP, nm, width - T.dp(170)), T.dp(72), mid - T.dp(3), nameP)
                val sub = if (kind[i] == 3) (d.transcript[r] ?: "Voicemail") else Fmt.rowDate(context, d.date[r])
                c.drawText(ellipsize(subP, sub, width - T.dp(130)), T.dp(72), mid + T.dp(19), subP)
                Icons.draw(c, Icons.PHONE, width - T.dp(30), mid, T.dp(22), T.blue)
                c.drawRect(T.dp(72), bottom - T.dp(0.5f), width.toFloat(), bottom, sepP)
            }
            2 -> {
                val k = ref[i]
                Avatars.draw(c, T.dp(38), mid, T.dp(22), cd.photo[k], Avatars.initials(cd.given[k], cd.family[k], cd.name[k]), this)
                nameP.color = T.label
                c.drawText(ellipsize(nameP, cd.name[k], width - T.dp(100)), T.dp(72), mid - (nameP.ascent() + nameP.descent()) / 2f, nameP)
                c.drawRect(T.dp(72), bottom - T.dp(0.5f), width.toFloat(), bottom, sepP)
            }
        }
    }

    override fun onRowTap(i: Int, x: Float, y: Float) {
        val d = Repo.calls; val cd = Repo.contacts
        when (kind[i]) {
            1, 3 -> { val r = ref[i]; if (x > width - T.dp(64)) Act.call(main, d.number[r]) else main.openCall(r) }
            2 -> main.openContact(cd.id[ref[i]])
            4 -> { when (ref[i]) { 1 -> allCalls = true; 2 -> allContacts = true; 3 -> allVm = true }; val s = scroll; compute(); scrollTo(s) }
        }
    }

    private val listener: () -> Unit = { if (q.isNotEmpty()) { val s = scroll; compute(); scrollTo(s) } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Repo.listen(listener) }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); Repo.unlisten(listener) }
}
