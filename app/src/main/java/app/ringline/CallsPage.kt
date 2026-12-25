package app.ringline

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.view.HapticFeedbackConstants
import kotlin.math.max
import kotlin.math.min

/** Filters of the Calls list. */
object Filter {
    const val ALL = 0; const val MISSED = 1; const val VOICEMAIL = 2; const val UNKNOWN = 3
    fun title(f: Int) = when (f) { MISSED -> "Missed"; VOICEMAIL -> "Voicemail"; UNKNOWN -> "Unknown Callers"; else -> "Calls" }
}

/** The Calls tab: favourites on top, then calls and voicemails in time order. */
class CallsPage(c: Context, val main: MainActivity) : GlassFrame(c) {
    val list = CallsList(c, this)
    private val shade = TopShade(c)
    val edit = GlassButton(c, text = "Edit")
    val filterBtn = GlassButton(c, icon = Icons.FILTER)

    init {
        addFill(list)
        addView(shade)
        addView(edit); addView(filterBtn)
        list.onScrolled = { s -> shade.update(s, list.title) }
        filterBtn.onTap = { showFilter() }
        edit.onTap = { showEdit() }
        filterBtn.on = Prefs.filter(c) != Filter.ALL
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        place(list, 0, 0, w, b - t)
        place(shade, 0, 0, w, Ins.top + T.dpi(56))
        val by = Ins.top + T.dpi(6)
        val bh = T.dpi(44)
        place(edit, T.dpi(16), by, edit.preferredWidth(), bh)
        place(filterBtn, w - T.dpi(16) - bh, by, bh, bh)
        shade.update(list.scroll, list.title)
    }

    private fun showFilter() {
        val root = findRoot() ?: return
        val f = Prefs.filter(context)
        fun set(v: Int) { Prefs.setFilter(context, v); filterBtn.on = v != Filter.ALL; filterBtn.invalidate(); list.rebuild(); list.scrollTo(0f) }
        Popup.menu(root, filterBtn, 0f, 0f, listOf(
            MenuItem("Calls", Icons.CALLS, checked = f == Filter.ALL) { set(Filter.ALL) },
            MenuItem("Missed", Icons.PHONE, checked = f == Filter.MISSED) { set(Filter.MISSED) },
            MenuItem("Voicemails", Icons.VOICEMAIL, checked = f == Filter.VOICEMAIL) { set(Filter.VOICEMAIL) },
            MenuItem("Unknown Callers", Icons.PERSON, checked = f == Filter.UNKNOWN) { set(Filter.UNKNOWN) },
            MenuItem("Manage Filtering", Icons.MORE, separatorBefore = true) { main.push(SettingsScreen(context, main)) },
        ))
    }

    private fun showEdit() {
        val root = findRoot() ?: return
        Popup.menu(root, edit, 0f, 0f, listOf(
            MenuItem("Edit Favorites", Icons.STAR) { main.push(FavoritesScreen(context, main, editing = true)) },
            MenuItem("Edit Voicemail Greeting", Icons.VOICEMAIL) { Voicemail.openSettings(main) },
            MenuItem("Clear All Calls…", Icons.TRASH, destructive = true) { confirmClear() },
            MenuItem("Settings", Icons.MORE, separatorBefore = true) { main.push(SettingsScreen(context, main)) },
        ))
    }

    private fun confirmClear() {
        val root = findRoot() ?: return
        val d = Repo.calls
        Popup.alert(root, "Clear all calls?", "This removes ${d.n} entries from your call history. Voicemails stay.", listOf(
            MenuItem("Cancel") {},
            MenuItem("Clear", destructive = true) {
                val ids = ArrayList<Long>()
                for (i in 0 until d.n) if (d.type[i].toInt() != CallsData.VOICEMAIL) for (x in d.ids[i]) ids.add(x)
                Repo.deleteCalls(context, ids.toLongArray())
            },
        ))
    }
}

/** Fades in under the top buttons once the large title scrolls away, and shows the small title. */
class TopShade(c: Context) : GlassPanel(c) {
    private var title: String? = null
    private val tp = T.text(17f, T.semibold)
    init { radius = 0f; rim = false; castShadow = false; backdropAlpha = 0f; setWillNotDraw(false) }
    fun update(scroll: Float, t: String?) {
        val a = ((scroll - T.dp(36)) / T.dp(16)).coerceIn(0f, 1f)
        if (a != backdropAlpha || t != title) { title = t; backdropAlpha = a; invalidate() }
    }
    override fun onDraw(canvas: Canvas) {
        val t = title ?: return
        if (backdropAlpha <= 0f) return
        tp.color = T.label; tp.alpha = (255 * backdropAlpha).toInt()
        val w = tp.measureText(t)
        canvas.drawText(t, (width - w) / 2f, Ins.top + T.dp(28) - (tp.ascent() + tp.descent()) / 2f, tp)
    }
}

class CallsList(c: Context, val page: CallsPage) : ScrollList(c) {
    private var filter = Prefs.filter(c)
    override val title: String get() = Filter.title(filter)

    private var rows = IntArray(0)          // positions into Repo.calls
    private var reminders: List<Store.Reminder> = emptyList()
    private var favs: List<Store.Fav> = emptyList()
    private var expanded = -1L              // voicemail row id that is open
    private var built = -1L

    private val nameP = T.text(17f, T.semibold)
    private val subP = T.text(15f, T.regular, T.label2)
    private val dateP = T.text(15f, T.regular, T.label2)
    private val favNameP = T.text(12f, T.regular)
    private val headP = T.text(20f, T.bold)
    private val linkP = T.text(17f, T.regular, T.blue)
    private val emptyP = T.text(17f, T.regular, T.label2)
    private val actP = T.text(15f, T.medium, 0xFFFFFFFF.toInt())
    private val actBg = T.fillPaint(0)
    private val dates = HashMap<Long, String>()

    private val rowH = T.dp(68)
    private val vmH = T.dp(178)
    private val remH = T.dp(60)

    init { rebuild() }

    fun rebuild() {
        filter = Prefs.filter(context)
        val d = Repo.calls; val cd = Repo.contacts
        val out = IntArray(d.n); var k = 0
        for (i in 0 until d.n) {
            val t = d.type[i].toInt()
            val keep = when (filter) {
                Filter.MISSED -> t == CallsData.MISSED || t == CallsData.VOICEMAIL || t == CallsData.REJECTED
                Filter.VOICEMAIL -> t == CallsData.VOICEMAIL
                Filter.UNKNOWN -> (t == CallsData.MISSED || t == CallsData.VOICEMAIL) && cd.byNumber(d.number[i]) < 0
                else -> true
            }
            if (keep) out[k++] = i
        }
        rows = out.copyOf(k)
        built = d.stamp xor cd.stamp
        reminders = if (filter == Filter.ALL) Store.reminders(context).sortedBy { it.at } else emptyList()
        favs = if (filter == Filter.ALL) Store.favorites(context) else emptyList()
        dates.clear()
        dataChanged()
    }

    // ---- Header: favourites grid ----
    private fun favCols() = 4
    private fun favShown() = min(favs.size, 8)
    private fun favCell() = (width - T.dp(16) * 2) / favCols()
    override fun headerHeight(): Float {
        if (favs.isEmpty()) return 0f
        val r = (favShown() + favCols() - 1) / favCols()
        return T.dp(6) + r * (favCell() * 0.62f + T.dp(36)) + T.dp(6)
    }
    override fun drawHeader(c: Canvas, top: Float) {
        val cw = favCell(); val rad = cw * 0.31f
        val cd = Repo.contacts
        val n = favShown()
        val clustered = favs.size > 8
        for (i in 0 until n) {
            val col = i % favCols(); val row = i / favCols()
            val cx = T.dp(16) + cw * (col + 0.5f)
            val cy = top + T.dp(6) + row * (cw * 0.62f + T.dp(36)) + rad
            if (clustered && i == 7) {
                // The eighth cell shows the rest as tiny faces and opens the full list.
                val rest = favs.size - 7
                for (k in 0 until min(4, rest)) {
                    val f = favs[7 + k]; val ci = cd.indexOfId(f.contactId)
                    val sx = cx + (if (k % 2 == 0) -1 else 1) * rad * 0.42f; val sy = cy + (if (k < 2) -1 else 1) * rad * 0.42f
                    Avatars.draw(c, sx, sy, rad * 0.4f, if (ci >= 0) cd.photo[ci] else null,
                        if (ci >= 0) Avatars.initials(cd.given[ci], cd.family[ci], cd.name[ci]) else "", this)
                }
                favNameP.color = T.blue
                val s = "Show All"; c.drawText(s, cx - favNameP.measureText(s) / 2f, cy + rad + T.dp(20), favNameP)
                continue
            }
            val f = favs[i]; val ci = cd.indexOfId(f.contactId)
            val name = if (ci >= 0) cd.name[ci] else f.label
            Avatars.draw(c, cx, cy, rad, if (ci >= 0) cd.photo[ci] else null,
                if (ci >= 0) Avatars.initials(cd.given[ci], cd.family[ci], cd.name[ci]) else Avatars.initials("", "", name), this)
            // Method badge
            val bi = when (f.method) { "message" -> Icons.MESSAGE; "video" -> Icons.VIDEO; "mail" -> Icons.MAIL; else -> Icons.PHONE }
            val bx = cx + rad * 0.72f; val by = cy + rad * 0.72f
            actBg.color = T.bg; c.drawCircle(bx, by, T.dp(11), actBg)
            actBg.color = if (f.method == "call") T.green else T.blue; c.drawCircle(bx, by, T.dp(9), actBg)
            Icons.draw(c, bi, bx, by, T.dp(11), 0xFFFFFFFF.toInt())
            favNameP.color = T.label
            val first = if (ci >= 0 && cd.given[ci].isNotEmpty()) cd.given[ci] else name
            val s = ellipsize(favNameP, first, cw - T.dp(6))
            c.drawText(s, cx - favNameP.measureText(s) / 2f, cy + rad + T.dp(20), favNameP)
        }
    }
    override fun onHeaderTap(x: Float, y: Float) {
        if (favs.isEmpty()) return
        val cw = favCell(); val top = topSpace() + titleHeight() + T.dp(6)
        val rowHh = cw * 0.62f + T.dp(36)
        val col = ((x - T.dp(16)) / cw).toInt(); val row = ((y - top) / rowHh).toInt()
        if (col !in 0 until favCols() || row < 0) return
        val i = row * favCols() + col
        if (i >= favShown()) return
        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        if (favs.size > 8 && i == 7) { page.main.push(FavoritesScreen(context, page.main, editing = false)); return }
        Favorites.use(page.main, favs[i])
    }
    override fun onHeaderLongPress(x: Float, y: Float): Boolean {
        if (favs.isEmpty()) return false
        val cw = favCell(); val top = topSpace() + titleHeight() + T.dp(6)
        val col = ((x - T.dp(16)) / cw).toInt(); val row = ((y - top) / (cw * 0.62f + T.dp(36))).toInt()
        val i = row * favCols() + col
        if (col !in 0 until favCols() || i !in 0 until favShown() || (favs.size > 8 && i == 7)) return false
        val f = favs[i]
        val root = findRoot() ?: return false
        Popup.menu(root, null, T.dp(16) + cw * (col + 0.5f), y - scroll + cw * 0.3f, listOf(
            MenuItem("Call", Icons.PHONE) { Favorites.use(page.main, Store.Fav(f.contactId, f.lookup, "call", f.value, f.label)) },
            MenuItem("Message", Icons.MESSAGE) { Act.message(page.main, f.value) },
            MenuItem("Contact Info", Icons.INFO) { page.main.openContact(f.contactId) },
            MenuItem("Edit Favorites", Icons.STAR) { page.main.push(FavoritesScreen(context, page.main, editing = true)) },
            MenuItem("Remove from Favorites", Icons.TRASH, destructive = true) {
                Store.saveFavorites(context, Store.favorites(context).filter { it !== f }); rebuild()
            },
        ))
        return true
    }

    // ---- Rows: reminders, then calls ----
    override fun measureRows(): Float {
        val n = reminders.size + rows.size + (if (rows.isEmpty()) 1 else 0)
        rowTop = FloatArray(n); rowCount = n
        var y = 0f
        val d = Repo.calls
        for (i in 0 until n) {
            rowTop[i] = y
            y += when {
                i < reminders.size -> remH
                rows.isEmpty() -> T.dp(200)
                else -> { val r = rows[i - reminders.size]; if (d.id[r] == expanded) vmH else rowH }
            }
        }
        return y
    }

    override fun rowPressable(i: Int) = !(rows.isEmpty() && i >= reminders.size)

    override fun drawRow(c: Canvas, i: Int, top: Float, bottom: Float) {
        c.drawRect(0f, top, width.toFloat(), bottom, bgP)
        drawPressed(c, i, top, bottom)
        if (i < reminders.size) { drawReminder(c, reminders[i], top, bottom); return }
        if (rows.isEmpty()) {
            val s = when (filter) { Filter.MISSED -> "No Missed Calls"; Filter.VOICEMAIL -> "No Voicemail"; Filter.UNKNOWN -> "No Unknown Callers"; else -> "No Recent Calls" }
            c.drawText(s, (width - emptyP.measureText(s)) / 2f, top + T.dp(90), emptyP)
            return
        }
        val r = rows[i - reminders.size]
        val d = Repo.calls; val cd = Repo.contacts
        val ci = cd.byNumber(d.number[r])
        val missed = d.isMissed(r)
        val av = T.dp(22)
        val ay = top + rowH / 2f
        Avatars.draw(c, T.dp(16) + av, ay, av, if (ci >= 0) cd.photo[ci] else null,
            if (ci >= 0) Avatars.initials(cd.given[ci], cd.family[ci], cd.name[ci]) else "", this)
        val tx = T.dp(72)
        val right = width - T.dp(56)
        // Date
        val ds = dates.getOrPut(d.id[r]) { Fmt.rowDate(context, d.date[r]) }
        val dw = dateP.measureText(ds)
        c.drawText(ds, right - dw, ay - T.dp(4), dateP)
        // Name
        var name = when {
            ci >= 0 -> cd.name[ci]
            d.cachedName[r].isNotEmpty() -> d.cachedName[r]
            d.number[r].isEmpty() -> "Unknown"
            else -> Num.format(d.number[r])
        }
        if (d.count[r] > 1) name += " (${d.count[r]})"
        nameP.color = if (missed) T.red else T.label
        c.drawText(ellipsize(nameP, name, right - dw - T.dp(8) - tx), tx, ay - T.dp(4), nameP)
        // Second line
        val t = d.type[r].toInt()
        var sx = tx
        if (t == CallsData.OUTGOING) { Icons.draw(c, Icons.OUTGOING, sx + T.dp(6), ay + T.dp(15), T.dp(11), T.label2); sx += T.dp(15) }
        val sub = when {
            t == CallsData.VOICEMAIL -> d.transcript[r]?.takeIf { it.isNotBlank() }?.replace('\n', ' ') ?: "Voicemail"
            t == CallsData.BLOCKED -> "Blocked"
            ci >= 0 -> cd.typeOf(d.number[r]).ifEmpty { "phone" }
            else -> if (d.number[r].isEmpty()) "No Caller ID" else "Unknown"
        }
        if (t == CallsData.VOICEMAIL) { Icons.draw(c, Icons.VOICEMAIL, sx + T.dp(8), ay + T.dp(15), T.dp(14), T.label2); sx += T.dp(20) }
        c.drawText(ellipsize(subP, sub, width - T.dp(64) - sx), sx, ay + T.dp(20), subP)
        // Call button
        Icons.draw(c, Icons.PHONE, width - T.dp(30), ay, T.dp(22), T.blue)
        if (d.id[r] == expanded) Voicemail.drawPlayer(c, this, r, top + rowH, width.toFloat())
        // Separator
        if (i + 1 < rowCount) c.drawRect(tx, bottom - T.dp(0.5f), width.toFloat(), bottom, sepP)
    }

    private fun drawReminder(c: Canvas, rm: Store.Reminder, top: Float, bottom: Float) {
        val ay = (top + bottom) / 2f
        actBg.color = T.fill; c.drawCircle(T.dp(38), ay, T.dp(22), actBg)
        Icons.draw(c, Icons.CLOCK, T.dp(38), ay, T.dp(22), T.blue)
        nameP.color = T.label
        c.drawText(ellipsize(nameP, "Call ${rm.name}", width - T.dp(140)), T.dp(72), ay - T.dp(3), nameP)
        val due = rm.at <= System.currentTimeMillis()
        subP.color = if (due) T.red else T.label2
        c.drawText(if (due) "Now" else Fmt.rowDate(context, rm.at), T.dp(72), ay + T.dp(19), subP)
        subP.color = T.label2
        Icons.draw(c, Icons.PHONE, width - T.dp(30), ay, T.dp(22), T.blue)
        c.drawRect(T.dp(72), bottom - T.dp(0.5f), width.toFloat(), bottom, sepP)
    }

    override fun onRowTap(i: Int, x: Float, y: Float) {
        if (i < reminders.size) {
            val rm = reminders[i]
            if (x > width - T.dp(64)) { Reminders.done(context, rm.id); Act.call(page.main, rm.number) }
            return
        }
        if (rows.isEmpty()) return
        val r = rows[i - reminders.size]
        val d = Repo.calls
        val (top, _) = rowBounds(i)
        if (d.id[r] == expanded && y > top + rowH) { Voicemail.tapPlayer(this, page.main, r, x, y - top - rowH, width.toFloat()); return }
        if (x > width - T.dp(64) && y < top + rowH) { Act.call(page.main, d.number[r]); return }
        if (d.type[r].toInt() == CallsData.VOICEMAIL) {
            expanded = if (expanded == d.id[r]) -1L else d.id[r]
            if (expanded == -1L) Voicemail.stop()
            Voicemail.markRead(context, d.voicemail[r])
            relayout(); return
        }
        page.main.openCall(r)
    }

    override fun onRowLongPress(i: Int, x: Float, y: Float) {
        val root = findRoot() ?: return
        if (i < reminders.size) {
            val rm = reminders[i]
            Popup.menu(root, null, x, y, listOf(
                MenuItem("Call", Icons.PHONE) { Reminders.done(context, rm.id); Act.call(page.main, rm.number) },
                MenuItem("Remove Reminder", Icons.TRASH, destructive = true) { Reminders.done(context, rm.id); rebuild() },
            )); return
        }
        if (rows.isEmpty()) return
        val r = rows[i - reminders.size]
        val d = Repo.calls; val cd = Repo.contacts
        val num = d.number[r]; val ci = cd.byNumber(num)
        val items = ArrayList<MenuItem>()
        if (num.isNotEmpty()) {
            items.add(MenuItem("Call", Icons.PHONE) { Act.call(page.main, num) })
            items.add(MenuItem("Message", Icons.MESSAGE) { Act.message(page.main, num) })
            items.add(MenuItem("Copy", Icons.COPY) { Act.copy(context, num) })
            if (ci >= 0) items.add(MenuItem("Contact Info", Icons.INFO) { page.main.openContact(cd.id[ci]) })
            else {
                items.add(MenuItem("Create New Contact", Icons.PERSON_ADD) { page.main.push(EditContactScreen(context, page.main, -1L, num)) })
                items.add(MenuItem("Add to Existing Contact", Icons.PERSON) { Act.addToExisting(page.main, num) })
            }
            items.add(MenuItem("Remind Me", Icons.CLOCK) { Reminders.ask(page.main, root, num, if (ci >= 0) cd.name[ci] else Num.format(num)) })
            val blocked = Act.isBlocked(context, num)
            items.add(MenuItem(if (blocked) "Unblock Caller" else "Block Caller", Icons.BLOCK, destructive = !blocked) { Act.block(context, num, !blocked) })
        }
        items.add(MenuItem("Delete", Icons.TRASH, destructive = true, separatorBefore = num.isNotEmpty()) { Repo.deleteCalls(context, d.ids[r]) })
        Popup.menu(root, null, x, y, items)
    }

    // ---- Swipe actions ----
    override fun swipeActions(i: Int): IntArray? {
        if (i < reminders.size) return intArrayOf(T.dpi(84))
        if (rows.isEmpty()) return null
        return intArrayOf(T.dpi(84), T.dpi(84))
    }
    override fun drawAction(c: Canvas, i: Int, action: Int, l: Float, t: Float, r: Float, b: Float) {
        val del = action == 0
        actBg.color = if (del) T.red else T.blue
        c.drawRect(l, t, r, b, actBg)
        val cx = (l + r) / 2f; val cy = (t + min(b, t + rowH)) / 2f
        if (r - l > T.dp(30)) {
            Icons.draw(c, if (del) Icons.TRASH else Icons.CLOCK, max(cx, if (del) l + T.dp(42) else cx), cy - T.dp(9), T.dp(20), 0xFFFFFFFF.toInt())
            val s = if (del) "Delete" else "Remind"
            c.drawText(s, max(cx, if (del) l + T.dp(42) else cx) - actP.measureText(s) / 2f, cy + T.dp(18), actP)
        }
    }
    override fun onAction(i: Int, action: Int) {
        if (i < reminders.size) { Reminders.done(context, reminders[i].id); rebuild(); return }
        val r = rows[i - reminders.size]
        val d = Repo.calls
        if (action == 0) {
            if (d.type[r].toInt() == CallsData.VOICEMAIL) Voicemail.delete(context, d.voicemail[r])
            Repo.deleteCalls(context, d.ids[r])
        } else {
            val root = findRoot() ?: return
            val cd = Repo.contacts; val ci = cd.byNumber(d.number[r])
            Reminders.ask(page.main, root, d.number[r], if (ci >= 0) cd.name[ci] else Num.format(d.number[r]))
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Repo.listen(listener); if (built != (Repo.calls.stamp xor Repo.contacts.stamp)) rebuild() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); Repo.unlisten(listener) }
    private val listener: () -> Unit = { rebuild() }

    fun swipeOpenAction(i: Int) { onAction(i, 1) }

    @Suppress("unused") private fun unused(a: Activity) = a
}
