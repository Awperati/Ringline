package app.ringline

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.graphics.Canvas
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Event
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Reading one contact's details. */
object Contact {
    class Details(
        val id: Long, val lookup: String, val name: String, val given: String, val family: String,
        val company: String, val photo: String?,
        val phones: List<Triple<String, String, Long>>, // label, number, data id
        val emails: List<Pair<String, String>>, val addresses: List<Pair<String, String>>,
        val birthday: String?, val note: String?, val rawId: Long,
    )

    fun numbers(c: Context, cid: Long): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        try {
            c.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.IS_SUPER_PRIMARY),
                Phone.CONTACT_ID + "=?", arrayOf(cid.toString()), Phone.IS_SUPER_PRIMARY + " DESC")?.use { cu ->
                while (cu.moveToNext()) {
                    val n = cu.getString(0) ?: continue
                    if (out.any { Num.key(it.second) == Num.key(n) }) continue
                    out.add(Phone.getTypeLabel(c.resources, cu.getInt(1), cu.getString(2)).toString().lowercase() to n)
                }
            }
        } catch (_: Exception) {}
        return out
    }

    fun load(c: Context, cid: Long): Details? {
        val cr = c.contentResolver
        var name = ""; var lookup = ""; var photo: String? = null
        try {
            cr.query(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, cid),
                arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY, ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.PHOTO_URI),
                null, null, null)?.use { cu -> if (!cu.moveToFirst()) return null; name = cu.getString(0) ?: ""; lookup = cu.getString(1) ?: ""; photo = cu.getString(2) } ?: return null
        } catch (_: Exception) { return null }
        var given = ""; var family = ""; var company = ""; var bday: String? = null; var note: String? = null; var rawId = -1L
        val phones = ArrayList<Triple<String, String, Long>>(); val emails = ArrayList<Pair<String, String>>(); val addr = ArrayList<Pair<String, String>>()
        try {
            cr.query(ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1,
                ContactsContract.Data.DATA2, ContactsContract.Data.DATA3, ContactsContract.Data._ID, ContactsContract.Data.RAW_CONTACT_ID),
                ContactsContract.Data.CONTACT_ID + "=?", arrayOf(cid.toString()), null)?.use { cu ->
                while (cu.moveToNext()) {
                    if (rawId < 0) rawId = cu.getLong(5)
                    val d1 = cu.getString(1) ?: ""
                    when (cu.getString(0)) {
                        StructuredName.CONTENT_ITEM_TYPE -> { given = cu.getString(2) ?: ""; family = cu.getString(3) ?: "" }
                        Phone.CONTENT_ITEM_TYPE -> if (phones.none { Num.key(it.second) == Num.key(d1) })
                            phones.add(Triple(Phone.getTypeLabel(c.resources, cu.getInt(2), cu.getString(3)).toString().lowercase(), d1, cu.getLong(4)))
                        Email.CONTENT_ITEM_TYPE -> emails.add(Email.getTypeLabel(c.resources, cu.getInt(2), cu.getString(3)).toString().lowercase() to d1)
                        StructuredPostal.CONTENT_ITEM_TYPE -> addr.add(StructuredPostal.getTypeLabel(c.resources, cu.getInt(2), cu.getString(3)).toString().lowercase() to d1)
                        Organization.CONTENT_ITEM_TYPE -> company = d1
                        Event.CONTENT_ITEM_TYPE -> if (cu.getInt(2) == Event.TYPE_BIRTHDAY) bday = d1
                        Note.CONTENT_ITEM_TYPE -> if (d1.isNotBlank()) note = d1
                    }
                }
            }
        } catch (_: Exception) {}
        return Details(cid, lookup, name, given, family, company, photo, phones, emails, addr, bday, note, rawId)
    }

    fun confirmDelete(main: MainActivity, root: RootFrame, cid: Long, name: String) {
        Popup.alert(root, "Delete $name?", "This contact is removed from this phone and from any account it syncs with.", listOf(
            MenuItem("Cancel") {},
            MenuItem("Delete Contact", destructive = true) {
                Bg.run {
                    try { main.contentResolver.delete(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, cid), null, null) } catch (_: Exception) {}
                }
                Store.saveFavorites(main, Store.favorites(main).filter { it.contactId != cid })
                main.popTo { it !is ContactScreen && it !is EditContactScreen }
            },
        ))
    }
}

/** The contact card. */
class ContactScreen(c: Context, main: MainActivity, val cid: Long, val myCard: Boolean = false) : CellScreen(c, main, "") {
    private var d: Contact.Details? = null
    private val nameP = T.text(28f, T.semibold)
    private val compP = T.text(15f, T.regular, T.label2)
    private val btnP = T.text(12f, T.regular, T.blue)
    private val btnBg = T.fillPaint(T.cell)
    private val rr = android.graphics.RectF()

    init {
        addRight(GlassButton(c, text = "Edit").also { it.onTap = { d?.let { x -> main.push(EditContactScreen(context, main, x.id, null)) } } })
        list.header = { cv, top -> drawHead(cv, top) }
        list.headerTap = { x, y -> tapHead(x, y) }
        reload()
    }

    private val listener: () -> Unit = { reload() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Repo.listen(listener) }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); Repo.unlisten(listener) }

    private fun reload() {
        Bg.run {
            val x = Contact.load(context, cid)
            Bg.ui { if (x == null) { if (d != null) main.pop() } else { d = x; build() } }
        }
    }

    private fun drawHead(c: Canvas, top: Float) {
        val x = d ?: return
        val r = T.dp(54)
        Avatars.draw(c, width / 2f, top + T.dp(8) + r, r, x.photo ?: Repo.contacts.let { cd -> cd.indexOfId(cid).let { if (it >= 0) cd.photo[it] else null } },
            Avatars.initials(x.given, x.family, x.name), list)
        val nm = x.name.ifEmpty { "No Name" }
        nameP.textSize = T.sp(28f)
        while (nameP.measureText(nm) > width - T.dp(40) && nameP.textSize > T.sp(18f)) nameP.textSize -= T.sp(1f)
        c.drawText(nm, (width - nameP.measureText(nm)) / 2f, top + T.dp(8) + r * 2 + T.dp(40), nameP)
        if (x.company.isNotEmpty()) c.drawText(x.company, (width - compP.measureText(x.company)) / 2f, top + r * 2 + T.dp(70), compP)
        // Four quick buttons
        val bt = top + headTop()
        val gap = T.dp(8); val bw = (width - T.dp(32) - gap * 3) / 4f
        val labels = arrayOf("message", "call", "video", "mail")
        val icons = intArrayOf(Icons.MESSAGE, Icons.PHONE, Icons.VIDEO, Icons.MAIL)
        for (i in 0 until 4) {
            val l = T.dp(16) + i * (bw + gap)
            val enabled = if (i == 3) x.emails.isNotEmpty() else x.phones.isNotEmpty()
            rr.set(l, bt, l + bw, bt + T.dp(64))
            c.drawRoundRect(rr, T.dp(12), T.dp(12), btnBg)
            val col = if (enabled) T.blue else T.label3
            Icons.draw(c, icons[i], rr.centerX(), bt + T.dp(25), T.dp(22), col)
            btnP.color = col
            c.drawText(labels[i], rr.centerX() - btnP.measureText(labels[i]) / 2f, bt + T.dp(52), btnP)
        }
    }
    private fun headTop() = T.dp(8) + T.dp(108) + T.dp(56) + (if (d?.company?.isNotEmpty() == true) T.dp(22) else 0f)

    private fun tapHead(x: Float, y: Float) {
        val dd = d ?: return
        val bt = headTop()
        if (y < bt || y > bt + T.dp(64)) return
        val gap = T.dp(8); val bw = (width - T.dp(32) - gap * 3) / 4f
        val i = ((x - T.dp(16)) / (bw + gap)).toInt().coerceIn(0, 3)
        val root = findRoot() ?: return
        fun pick(list: List<Pair<String, String>>, go: (String) -> Unit) {
            if (list.isEmpty()) return
            if (list.size == 1) { go(list[0].second); return }
            Popup.menu(root, null, x, y + T.dp(200), list.map { (l, v) -> MenuItem("$l  ${Num.format(v).ifEmpty { v }}") { go(v) } })
        }
        val nums = dd.phones.map { it.first to it.second }
        when (i) {
            0 -> pick(nums) { Act.message(main, it) }
            1 -> pick(nums) { Act.call(main, it) }
            2 -> pick(nums) { Act.video(main, it) }
            3 -> pick(dd.emails) { Act.email(main, it) }
        }
    }

    private fun build() {
        val x = d ?: return
        list.headerH = headTop() + T.dp(64) + T.dp(8)
        val cells = ArrayList<Cell>()
        val root = { findRoot() }
        for ((label, num, _) in x.phones) {
            cells.add(Cell(Cell.VALUE, label, Num.format(num).ifEmpty { num }, tap = { Act.call(main, num) }, hold = {
                root()?.let { r -> Popup.menu(r, null, width / 2f, height / 2f, listOf(
                    MenuItem("Call", Icons.PHONE) { Act.call(main, num) },
                    MenuItem("Message", Icons.MESSAGE) { Act.message(main, num) },
                    MenuItem("Copy", Icons.COPY) { Act.copy(context, num) },
                    MenuItem("Add to Favorites", Icons.STAR) { Favorites.add(context, x.id, x.lookup, "call", num, x.name) },
                )) }
            }))
        }
        if (x.phones.isNotEmpty()) cells.add(Cell(Cell.GAP))
        for ((label, mail) in x.emails) cells.add(Cell(Cell.VALUE, label, mail, tap = { Act.email(main, mail) }, hold = { Act.copy(context, mail) }))
        if (x.emails.isNotEmpty()) cells.add(Cell(Cell.GAP))
        for ((label, a) in x.addresses) cells.add(Cell(Cell.NOTE, label, a))
        x.birthday?.let { cells.add(Cell(Cell.VALUE, "birthday", it)) }
        if (x.addresses.isNotEmpty() || x.birthday != null) cells.add(Cell(Cell.GAP))
        cells.add(Cell(Cell.NOTE, "Notes", x.note ?: ""))
        cells.add(Cell(Cell.GAP))
        // Recent calls with this contact
        val cd = Repo.calls
        val keys = x.phones.map { Num.key(it.second) }.toSet()
        var shown = 0
        for (i in 0 until cd.n) {
            if (Num.key(cd.number[i]) !in keys) continue
            val t = cd.type[i].toInt()
            val what = when (t) { CallsData.OUTGOING -> "Outgoing Call"; CallsData.MISSED -> "Missed Call"; CallsData.VOICEMAIL -> "Voicemail"; CallsData.BLOCKED -> "Blocked Call"; CallsData.REJECTED -> "Declined Call"; else -> "Incoming Call" }
            val det = Fmt.rowDate(context, cd.date[i]) + if (cd.duration[i] > 0) " · " + Fmt.durationWords(cd.duration[i]) else ""
            if (shown == 0) cells.add(Cell(Cell.HEADER, "Recent Calls"))
            cells.add(Cell(Cell.PLAIN, what, det))
            if (++shown >= 5) break
        }
        if (shown > 0) cells.add(Cell(Cell.GAP))
        val first = x.phones.firstOrNull()?.second
        if (first != null) cells.add(Cell(Cell.ACTION, "Send Message", tap = { Act.message(main, first) }))
        cells.add(Cell(Cell.ACTION, "Share Contact", tap = { Act.share(main, x.lookup) }))
        if (first != null && !Store.isFavorite(context, x.id)) cells.add(Cell(Cell.ACTION, "Add to Favorites", tap = {
            Favorites.add(context, x.id, x.lookup, "call", first, x.name); build()
        }))
        cells.add(Cell(Cell.GAP))
        if (first != null) {
            val blocked = x.phones.any { Act.isBlocked(context, it.second) }
            cells.add(Cell(Cell.DESTRUCTIVE, if (blocked) "Unblock Contact" else "Block Contact", tap = {
                for (p in x.phones) Act.block(context, p.second, !blocked)
                Bg.main.postDelayed({ build() }, 300)
            }))
        }
        list.setData(cells)
    }
}

/** Adding or editing a contact. Ordinary text fields. */
class EditContactScreen(c: Context, val main: MainActivity, val cid: Long, prefillNumber: String?) : Screen(c) {
    private val scroll = ScrollView(c)
    private val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private val cancel = GlassButton(c, text = "Cancel")
    private val done = GlassButton(c, text = "Done").also { it.color = T.blue }
    private val first = field("First name"); private val last = field("Last name"); private val company = field("Company")
    private val phones = ArrayList<Pair<EditText, Long>>()
    private val emails = ArrayList<EditText>()
    private val note = field("Notes").apply { minLines = 3; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
    private var orig: Contact.Details? = null
    private val phoneGroup = group(); private val mailGroup = group()

    init {
        setBackgroundColor(T.groupedBg)
        addView(scroll); addView(cancel); addView(done)
        scroll.addView(col)
        scroll.isVerticalScrollBarEnabled = false
        col.addView(View(c), LinearLayout.LayoutParams(1, Ins.top + T.dpi(70)))
        col.addView(group(first, last, company))
        col.addView(gap())
        col.addView(phoneGroup)
        col.addView(addRow("add phone") { addPhone("", -1) })
        col.addView(gap())
        col.addView(mailGroup)
        col.addView(addRow("add email") { addEmail("") })
        col.addView(gap())
        col.addView(group(note))
        if (cid >= 0) {
            col.addView(gap())
            col.addView(TextView(c).apply {
                text = "Delete Contact"; setTextColor(T.red); textSize = 17f; setPadding(T.dpi(16), T.dpi(13), T.dpi(16), T.dpi(13))
                background = roundBg(); setOnClickListener { findRoot()?.let { r -> Contact.confirmDelete(main, r, cid, orig?.name ?: "") } }
            }, lp())
        }
        col.addView(View(c), LinearLayout.LayoutParams(1, T.dpi(300)))
        cancel.onTap = { main.pop() }
        done.onTap = { save() }
        if (cid >= 0) Bg.run { val d = Contact.load(c, cid); Bg.ui { d?.let { fill(it) } } }
        else { if (prefillNumber != null) addPhone(prefillNumber, -1); if (phones.isEmpty()) addPhone("", -1) }
    }

    private fun fill(d: Contact.Details) {
        orig = d
        first.setText(d.given); last.setText(d.family); company.setText(d.company); note.setText(d.note ?: "")
        if (d.given.isEmpty() && d.family.isEmpty()) first.setText(d.name)
        for (p in d.phones) addPhone(p.second, p.third)
        if (d.phones.isEmpty()) addPhone("", -1)
        for (e in d.emails) addEmail(e.second)
    }

    private fun lp() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(T.dpi(16), 0, T.dpi(16), 0) }
    private fun roundBg() = android.graphics.drawable.GradientDrawable().apply { setColor(T.cell); cornerRadius = T.dp(12) }
    private fun gap() = View(context).apply { layoutParams = LinearLayout.LayoutParams(1, T.dpi(28)) }
    private fun field(hint: String) = EditText(context).apply {
        this.hint = hint; textSize = 17f; setTextColor(T.label); setHintTextColor(T.label3); background = null
        setPadding(T.dpi(16), T.dpi(12), T.dpi(16), T.dpi(12)); isSingleLine = true
    }
    private fun group(vararg v: View) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL; background = roundBg(); layoutParams = lp()
        showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        dividerDrawable = android.graphics.drawable.InsetDrawable(android.graphics.drawable.ColorDrawable(T.sep), T.dpi(16), 0, 0, 0).let {
            android.graphics.drawable.LayerDrawable(arrayOf(it)).apply { setLayerHeight(0, 1) }
        }
        for (x in v) addView(x)
    }
    private fun addRow(label: String, go: () -> Unit) = TextView(context).apply {
        text = "⊕  $label"; setTextColor(T.green); textSize = 17f; setPadding(T.dpi(32), T.dpi(10), T.dpi(16), T.dpi(10))
        setOnClickListener { go() }
    }
    private fun addPhone(n: String, dataId: Long) {
        val f = field("phone").apply { setText(n); inputType = InputType.TYPE_CLASS_PHONE }
        phones.add(f to dataId); phoneGroup.addView(f)
    }
    private fun addEmail(s: String) {
        val f = field("email").apply { setText(s); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
        emails.add(f); mailGroup.addView(f)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        scroll.setPadding(0, 0, 0, Ins.ime)
        place(scroll, 0, 0, w, b - t)
        val bh = T.dpi(44)
        place(cancel, T.dpi(16), Ins.top + T.dpi(6), cancel.preferredWidth(), bh)
        place(done, w - T.dpi(16) - done.preferredWidth(), Ins.top + T.dpi(6), done.preferredWidth(), bh)
    }
    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, h)
        scroll.measure(MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.EXACTLY))
    }

    private fun save() {
        val g = first.text.toString().trim(); val f = last.text.toString().trim(); val co = company.text.toString().trim()
        val nums = phones.map { it.first.text.toString().trim() to it.second }
        val mails = emails.map { it.text.toString().trim() }.filter { it.isNotEmpty() }
        val nt = note.text.toString().trim()
        if (g.isEmpty() && f.isEmpty() && co.isEmpty() && nums.all { it.first.isEmpty() }) { main.pop(); return }
        val o = orig
        Bg.run {
            val ops = ArrayList<ContentProviderOperation>()
            val D = ContactsContract.Data.CONTENT_URI
            if (o == null || o.rawId < 0) {
                ops.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null).withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null).build())
                fun ins(mime: String) = ContentProviderOperation.newInsert(D).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0).withValue(ContactsContract.Data.MIMETYPE, mime)
                ops.add(ins(StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.GIVEN_NAME, g).withValue(StructuredName.FAMILY_NAME, f).build())
                if (co.isNotEmpty()) ops.add(ins(Organization.CONTENT_ITEM_TYPE).withValue(Organization.COMPANY, co).build())
                for ((n, _) in nums) if (n.isNotEmpty()) ops.add(ins(Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, n).withValue(Phone.TYPE, Phone.TYPE_MOBILE).build())
                for (m in mails) ops.add(ins(Email.CONTENT_ITEM_TYPE).withValue(Email.ADDRESS, m).withValue(Email.TYPE, Email.TYPE_HOME).build())
                if (nt.isNotEmpty()) ops.add(ins(Note.CONTENT_ITEM_TYPE).withValue(Note.NOTE, nt).build())
            } else {
                val raw = o.rawId
                fun del(mime: String) = ContentProviderOperation.newDelete(D).withSelection(ContactsContract.Data.RAW_CONTACT_ID + "=? AND " + ContactsContract.Data.MIMETYPE + "=?", arrayOf(raw.toString(), mime)).build()
                fun ins(mime: String) = ContentProviderOperation.newInsert(D).withValue(ContactsContract.Data.RAW_CONTACT_ID, raw).withValue(ContactsContract.Data.MIMETYPE, mime)
                ops.add(del(StructuredName.CONTENT_ITEM_TYPE))
                ops.add(ins(StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.GIVEN_NAME, g).withValue(StructuredName.FAMILY_NAME, f).build())
                ops.add(del(Organization.CONTENT_ITEM_TYPE))
                if (co.isNotEmpty()) ops.add(ins(Organization.CONTENT_ITEM_TYPE).withValue(Organization.COMPANY, co).build())
                // Phones: update kept rows in place so their labels survive, delete cleared ones, insert new ones.
                for ((n, id) in nums) {
                    if (id >= 0) {
                        if (n.isEmpty()) ops.add(ContentProviderOperation.newDelete(ContentUris.withAppendedId(D, id)).build())
                        else ops.add(ContentProviderOperation.newUpdate(ContentUris.withAppendedId(D, id)).withValue(Phone.NUMBER, n).build())
                    } else if (n.isNotEmpty()) ops.add(ins(Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, n).withValue(Phone.TYPE, Phone.TYPE_MOBILE).build())
                }
                ops.add(del(Email.CONTENT_ITEM_TYPE))
                for (m in mails) ops.add(ins(Email.CONTENT_ITEM_TYPE).withValue(Email.ADDRESS, m).withValue(Email.TYPE, Email.TYPE_HOME).build())
                ops.add(del(Note.CONTENT_ITEM_TYPE))
                if (nt.isNotEmpty()) ops.add(ins(Note.CONTENT_ITEM_TYPE).withValue(Note.NOTE, nt).build())
            }
            val ok = try { main.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops); true } catch (_: Exception) { false }
            Bg.ui { if (!ok) Toast.makeText(main, "Could not save the contact.", Toast.LENGTH_LONG).show() else main.pop() }
        }
    }

    override fun onBack(): Boolean = false
}

/** All favourites, with Edit to reorder and remove. */
class FavoritesScreen(c: Context, main: MainActivity, var editing: Boolean) : CellScreen(c, main, "Favorites") {
    init {
        val b = GlassButton(c, text = if (editing) "Done" else "Edit")
        b.onTap = { editing = !editing; b.text = if (editing) "Done" else "Edit"; requestLayout(); b.invalidate(); build() }
        addRight(b)
        build()
    }
    private fun build() {
        val favs = Store.favorites(context)
        val cd = Repo.contacts
        val cells = ArrayList<Cell>()
        cells.add(Cell(Cell.GAP))
        for ((i, f) in favs.withIndex()) {
            val ci = cd.indexOfId(f.contactId)
            val name = if (ci >= 0) cd.name[ci] else f.label
            val what = when (f.method) { "message" -> "message"; "video" -> "video"; "mail" -> "mail"; else -> "call" }
            if (editing) {
                cells.add(Cell(Cell.PLAIN, name, if (i > 0) "Move Up" else "", icon = Icons.TRASH, color = T.red, tap = {
                    Store.saveFavorites(context, favs.filterIndexed { k, _ -> k != i }); build()
                }, hold = {
                    if (i > 0) { val l = ArrayList(favs); val x = l.removeAt(i); l.add(i - 1, x); Store.saveFavorites(context, l); build() }
                }))
            } else {
                cells.add(Cell(Cell.PLAIN, name, "$what  " + (Num.format(f.value).ifEmpty { f.value }), icon = if (f.method == "call") Icons.PHONE else Icons.MESSAGE,
                    color = if (f.method == "call") T.green else T.blue, tap = { Favorites.use(main, f) }))
            }
        }
        if (favs.isEmpty()) cells.add(Cell(Cell.FOOTER, detail = "No favourites yet. Touch and hold a contact, or open a contact card, and choose Add to Favorites."))
        if (editing && favs.isNotEmpty()) cells.add(Cell(Cell.FOOTER, detail = "Tap a row to remove it. Touch and hold a row to move it up."))
        list.setData(cells)
    }
}

object Favorites {
    fun add(c: Context, cid: Long, lookup: String, method: String, value: String, name: String) {
        val l = ArrayList(Store.favorites(c))
        if (l.any { it.contactId == cid && it.method == method }) return
        l.add(Store.Fav(cid, lookup, method, value, name))
        Store.saveFavorites(c, l)
        Toast.makeText(c, "Added to Favorites", Toast.LENGTH_SHORT).show()
        Repo.reload()
    }
    fun use(main: MainActivity, f: Store.Fav) {
        when (f.method) {
            "message" -> Act.message(main, f.value)
            "video" -> Act.video(main, f.value)
            "mail" -> Act.email(main, f.value)
            else -> Act.call(main, f.value)
        }
    }
}

/** What happened with one entry of the call list. */
class CallDetailScreen(c: Context, main: MainActivity, row: Int) : CellScreen(c, main, "") {
    init {
        val d = Repo.calls; val cd = Repo.contacts
        val num = d.number[row]; val ci = cd.byNumber(num)
        val name = if (ci >= 0) cd.name[ci] else if (num.isEmpty()) "Unknown" else Num.format(num)
        val nameP = T.text(28f, T.semibold); val subP = T.text(15f, T.regular, T.label2)
        list.headerH = T.dp(190)
        list.header = { cv, top ->
            val r = T.dp(46)
            Avatars.draw(cv, width / 2f, top + T.dp(8) + r, r, if (ci >= 0) cd.photo[ci] else null,
                if (ci >= 0) Avatars.initials(cd.given[ci], cd.family[ci], cd.name[ci]) else "", list)
            cv.drawText(name, (width - nameP.measureText(name)) / 2f, top + r * 2 + T.dp(46), nameP)
            val s = if (ci >= 0) cd.typeOf(num) + "  " + Num.format(num) else if (num.isEmpty()) "No Caller ID" else ""
            cv.drawText(s, (width - subP.measureText(s)) / 2f, top + r * 2 + T.dp(70), subP)
        }
        val cells = ArrayList<Cell>()
        cells.add(Cell(Cell.HEADER, Fmt.longDate(c, d.date[row])))
        for (id in d.ids[row]) {
            // Each row of the group: read type, time and duration from the log.
            try {
                c.contentResolver.query(android.provider.CallLog.Calls.CONTENT_URI, arrayOf(android.provider.CallLog.Calls.TYPE, android.provider.CallLog.Calls.DATE, android.provider.CallLog.Calls.DURATION),
                    android.provider.CallLog.Calls._ID + "=?", arrayOf(id.toString()), null)?.use { cu ->
                    if (cu.moveToFirst()) {
                        val t = cu.getInt(0)
                        val what = when (t) { CallsData.OUTGOING -> "Outgoing Call"; CallsData.MISSED -> "Missed Call"; CallsData.VOICEMAIL -> "Voicemail"; CallsData.BLOCKED -> "Blocked Call"; CallsData.REJECTED -> "Declined Call"; else -> "Incoming Call" }
                        val dur = cu.getInt(2)
                        cells.add(Cell(Cell.PLAIN, Fmt.time(c, cu.getLong(1)) + "   " + what, if (dur > 0) Fmt.durationWords(dur) else if (t == CallsData.OUTGOING) "Cancelled" else ""))
                    }
                }
            } catch (_: Exception) {}
        }
        cells.add(Cell(Cell.GAP))
        if (num.isNotEmpty()) {
            cells.add(Cell(Cell.ACTION, "Call", tap = { Act.call(main, num) }))
            cells.add(Cell(Cell.ACTION, "Send Message", tap = { Act.message(main, num) }))
            if (ci >= 0) cells.add(Cell(Cell.ACTION, "Contact Info", tap = { main.openContact(cd.id[ci]) }))
            else {
                cells.add(Cell(Cell.ACTION, "Create New Contact", tap = { main.push(EditContactScreen(context, main, -1L, num)) }))
                cells.add(Cell(Cell.ACTION, "Add to Existing Contact", tap = { Act.addToExisting(main, num) }))
            }
            cells.add(Cell(Cell.ACTION, "Share", tap = {
                try { main.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, Num.format(num)), "Share")) } catch (_: Exception) {}
            }))
            cells.add(Cell(Cell.GAP))
            val blocked = Act.isBlocked(c, num)
            cells.add(Cell(Cell.DESTRUCTIVE, if (blocked) "Unblock this Caller" else "Block this Caller", tap = { Act.block(context, num, !blocked); main.pop() }))
        }
        cells.add(Cell(Cell.DESTRUCTIVE, "Delete from Calls", tap = { Repo.deleteCalls(context, d.ids[row]); main.pop() }))
        list.setData(cells)
    }
}
