package app.ringline

import android.content.Context
import android.graphics.Canvas
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

/** The Contacts tab: search field, My Card, then sections A to Z with an index on the right. */
class ContactsPage(c: Context, val main: MainActivity) : GlassFrame(c) {
    val list = ContactsList(c, this)
    private val shade = TopShade(c)
    private val plus = GlassButton(c, icon = Icons.PLUS)
    private val index = IndexBar(c, list)

    init {
        addFill(list); addView(index); addView(shade); addView(plus)
        list.onScrolled = { s -> shade.update(s, "Contacts") }
        plus.onTap = { main.push(EditContactScreen(context, main, -1L, null)) }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t
        place(list, 0, 0, w, h)
        place(shade, 0, 0, w, Ins.top + T.dpi(56))
        val bh = T.dpi(44)
        place(plus, w - T.dpi(16) - bh, Ins.top + T.dpi(6), bh, bh)
        val it = (list.rowsStart()).toInt().coerceAtMost(h / 3)
        place(index, w - T.dpi(22), Ins.top + T.dpi(120), T.dpi(22), (h - Ins.tabBarSpace() - Ins.top - T.dpi(130)).toInt().coerceAtLeast(0))
        if (it < 0) requestLayout()
    }
}

class ContactsList(c: Context, val page: ContactsPage) : ScrollList(c) {
    override val title = "Contacts"
    private var kind = IntArray(0)   // -1 section header, >=0 contact index
    private var label = arrayOf<String>()
    var sectionLabels = arrayOf<String>(); private set
    private var sectionRow = IntArray(0)

    private val nameP = T.text(17f, T.regular)
    private val boldP = T.text(17f, T.semibold)
    private val headP = T.text(15f, T.semibold, T.label2)
    private val fieldP = T.text(17f, T.regular, T.label2)
    private val myP = T.text(20f, T.semibold)
    private val subP = T.text(13f, T.regular, T.label2)
    private val countP = T.text(15f, T.regular, T.label2)
    private val stickyBg = T.fillPaint(T.bg)
    private val fieldBg = T.fillPaint(T.fill)

    private val rowH = T.dp(44)
    private val headH = T.dp(30)
    private var built = -1L

    init { rebuild() }

    fun rebuild() {
        val d = Repo.contacts
        val k = ArrayList<Int>(d.n + 30); val lb = ArrayList<String>(); val sl = ArrayList<String>(); val sr = ArrayList<Int>()
        var last: String? = null
        for (i in 0 until d.n) {
            val s = d.section[i]
            if (s != last) { sl.add(s); sr.add(k.size); k.add(-1); lb.add(s); last = s }
            k.add(i); lb.add("")
        }
        kind = k.toIntArray(); label = lb.toTypedArray(); sectionLabels = sl.toTypedArray(); sectionRow = sr.toIntArray()
        built = d.stamp
        dataChanged()
    }

    override fun headerHeight(): Float = T.dp(52) + (if (Repo.contacts.myName != null) T.dp(84) else 0f)
    override fun drawHeader(c: Canvas, top: Float) {
        rr.set(T.dp(16), top + T.dp(4), width - T.dp(16), top + T.dp(42))
        c.drawRoundRect(rr, T.dp(19), T.dp(19), fieldBg)
        Icons.draw(c, Icons.SEARCH, T.dp(34), rr.centerY(), T.dp(17), T.label2)
        c.drawText("Search", T.dp(50), rr.centerY() - (fieldP.ascent() + fieldP.descent()) / 2f, fieldP)
        val my = Repo.contacts.myName ?: return
        val y = top + T.dp(52)
        Avatars.draw(c, T.dp(16) + T.dp(30), y + T.dp(40), T.dp(30), null, Avatars.initials("", "", my), this)
        c.drawText(ellipsize(myP, my, width - T.dp(120)), T.dp(92), y + T.dp(38), myP)
        c.drawText("My Card", T.dp(92), y + T.dp(58), subP)
        c.drawRect(T.dp(16), y + T.dp(83.5f), width.toFloat(), y + T.dp(84), sepP)
    }
    override fun onHeaderTap(x: Float, y: Float) {
        val rel = y - topSpace() - titleHeight()
        if (rel < T.dp(48)) page.main.startSearch()
        else page.main.openMyCard()
    }

    override fun measureRows(): Float {
        val n = kind.size + 1
        rowTop = FloatArray(n); rowCount = n
        var y = 0f
        for (i in 0 until n) { rowTop[i] = y; y += if (i == kind.size) T.dp(64) else if (kind[i] < 0) headH else rowH }
        return y
    }

    override fun rowPressable(i: Int) = i < kind.size && kind[i] >= 0

    override fun drawRow(c: Canvas, i: Int, top: Float, bottom: Float) {
        c.drawRect(0f, top, width.toFloat(), bottom, bgP)
        if (i == kind.size) {
            val n = Repo.contacts.n
            val s = if (n == 0) "No Contacts" else "$n Contact" + (if (n == 1) "" else "s")
            c.drawText(s, (width - countP.measureText(s)) / 2f, top + T.dp(32), countP); return
        }
        val k = kind[i]
        if (k < 0) { drawSection(c, label[i], top); return }
        drawPressed(c, i, top, bottom)
        val d = Repo.contacts
        val y = (top + bottom) / 2f - (nameP.ascent() + nameP.descent()) / 2f
        val g = d.given[k]; val f = d.family[k]
        val maxW = width - T.dp(48)
        if (g.isNotEmpty() && f.isNotEmpty() && d.name[k].startsWith(g) && d.name[k].endsWith(f)) {
            // First name regular, last name bold, as sorted by last name.
            val a = d.name[k].substring(0, d.name[k].length - f.length)
            val aw = nameP.measureText(a)
            c.drawText(ellipsize(nameP, a, maxW), T.dp(16), y, nameP)
            if (aw < maxW) c.drawText(ellipsize(boldP, f, maxW - aw), T.dp(16) + aw, y, boldP)
        } else {
            c.drawText(ellipsize(boldP, d.name[k].ifEmpty { "No Name" }, maxW), T.dp(16), y, boldP)
        }
        if (i + 1 < kind.size && kind[i + 1] >= 0) c.drawRect(T.dp(16), bottom - T.dp(0.5f), width.toFloat(), bottom, sepP)
    }

    private fun drawSection(c: Canvas, s: String, top: Float) {
        c.drawRect(0f, top, width.toFloat(), top + headH, stickyBg)
        c.drawText(s, T.dp(16), top + headH / 2f - (headP.ascent() + headP.descent()) / 2f, headP)
        c.drawRect(T.dp(16), top + headH - T.dp(0.5f), width.toFloat(), top + headH, sepP)
    }

    override fun drawOverlay(c: Canvas) {
        // Sticky section header under the top bar.
        val barBottom = Ins.top + T.dp(56)
        val r = rowAt(barBottom)
        if (r < 0 || r >= kind.size) return
        var s = -1
        var lo = 0; var hi = sectionRow.size - 1
        while (lo <= hi) { val m = (lo + hi) ushr 1; if (sectionRow[m] <= r) { s = m; lo = m + 1 } else hi = m - 1 }
        if (s < 0) return
        val (top, _) = rowBounds(sectionRow[s])
        if (top >= barBottom) return
        var y = barBottom
        if (s + 1 < sectionRow.size) { val (nt, _) = rowBounds(sectionRow[s + 1]); if (nt - headH < y) y = nt - headH }
        drawSection(c, sectionLabels[s], y)
    }

    fun jumpTo(section: Int) {
        if (section !in sectionRow.indices) return
        scrollTo(rowsStart() + rowTop[sectionRow[section]] - Ins.top - T.dp(56))
    }

    override fun onRowTap(i: Int, x: Float, y: Float) {
        if (i >= kind.size || kind[i] < 0) return
        page.main.openContact(Repo.contacts.id[kind[i]])
    }

    override fun onRowLongPress(i: Int, x: Float, y: Float) {
        if (i >= kind.size || kind[i] < 0) return
        val k = kind[i]; val d = Repo.contacts; val cid = d.id[k]
        val root = findRoot() ?: return
        val nums = Contact.numbers(context, cid)
        val items = ArrayList<MenuItem>()
        if (nums.isNotEmpty()) {
            items.add(MenuItem("Call", Icons.PHONE) { Act.call(page.main, nums[0].second) })
            items.add(MenuItem("Message", Icons.MESSAGE) { Act.message(page.main, nums[0].second) })
        }
        val fav = Store.isFavorite(context, cid)
        if (!fav && nums.isNotEmpty()) items.add(MenuItem("Add to Favorites", Icons.STAR) { Favorites.add(context, cid, d.lookup[k], "call", nums[0].second, d.name[k]) })
        items.add(MenuItem("Share Contact", Icons.SHARE) { Act.share(page.main, d.lookup[k]) })
        items.add(MenuItem("Delete Contact", Icons.TRASH, destructive = true, separatorBefore = true) { Contact.confirmDelete(page.main, root, cid, d.name[k]) })
        Popup.menu(root, null, x, y, items, d.name[k])
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Repo.listen(listener); if (built != Repo.contacts.stamp) { rebuild(); (parent as? View)?.requestLayout() } }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); Repo.unlisten(listener) }
    private val listener: () -> Unit = { rebuild(); (parent as? View)?.requestLayout() }
}

/** Letters on the right edge. Drag along them to jump. */
class IndexBar(c: Context, val list: ContactsList) : View(c) {
    private val p = T.text(11f, T.semibold, T.blue)
    private var last = -1
    override fun onDraw(canvas: Canvas) {
        val s = list.sectionLabels
        if (s.size < 2) return
        val step = min(T.sp(15f), height.toFloat() / s.size)
        val y0 = (height - step * s.size) / 2f
        for ((i, l) in s.withIndex()) {
            val w = p.measureText(l)
            canvas.drawText(l, (width - w) / 2f, y0 + step * (i + 0.5f) - (p.ascent() + p.descent()) / 2f, p)
        }
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val s = list.sectionLabels
        if (s.size < 2) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent.requestDisallowInterceptTouchEvent(true)
                val step = min(T.sp(15f), height.toFloat() / s.size)
                val y0 = (height - step * s.size) / 2f
                val i = ((e.y - y0) / step).toInt().coerceIn(0, s.size - 1)
                if (i != last) { last = i; performHapticFeedback(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK); list.jumpTo(i) }
            }
            else -> last = -1
        }
        return true
    }
}
