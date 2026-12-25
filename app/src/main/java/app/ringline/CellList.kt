package app.ringline

import android.content.Context
import android.graphics.Canvas
import kotlin.math.max

/** One row of a grouped list. */
class Cell(
    val kind: Int,
    val text: String = "",
    val detail: String = "",
    val icon: Int = -1,
    var on: Boolean = false,
    val color: Int = 0,
    val tap: (() -> Unit)? = null,
    val hold: (() -> Unit)? = null,
) {
    companion object {
        const val GAP = 0          // space between groups
        const val VALUE = 1        // small label above a blue value (numbers, emails)
        const val ACTION = 2       // blue text
        const val DESTRUCTIVE = 3  // red text
        const val NAV = 4          // text with a chevron
        const val TOGGLE = 5       // text with a switch
        const val FOOTER = 6       // small grey text under a group
        const val PLAIN = 7        // text with detail on the right
        const val HEADER = 8       // section title above a group
        const val NOTE = 9         // label above multi-line text
        const val CHECK = 10       // text with a check mark when on
    }
}

/** A list of grouped cells with rounded groups, and an optional custom header block. */
open class CellList(c: Context) : ScrollList(c) {
    override val grouped = true
    var cells: List<Cell> = emptyList()
    var header: ((Canvas, Float) -> Unit)? = null
    var headerH = 0f
    var headerTap: ((Float, Float) -> Unit)? = null
    var topPad = Ins.top + T.dp(56)

    private val textP = T.text(17f, T.regular)
    private val labelP = T.text(14f, T.regular)
    private val valueP = T.text(17f, T.regular, T.blue)
    private val smallP = T.text(13f, T.regular, T.label2)
    private val switchP = T.fillPaint(0)
    private val knobP = T.fillPaint(0xFFFFFFFF.toInt()).apply { setShadowLayer(T.dp(2), 0f, T.dp(1), 0x33000000) }
    private val noteLines = HashMap<Int, List<String>>()

    override fun topSpace() = topPad
    override fun bottomSpace(): Float = T.dp(40) + Ins.bottom
    override fun headerHeight() = headerH
    override fun drawHeader(c: Canvas, top: Float) { header?.invoke(c, top) }
    override fun onHeaderTap(x: Float, y: Float) { headerTap?.invoke(x, y - topSpace() - titleHeight()) }

    private fun h(i: Int, cell: Cell): Float = when (cell.kind) {
        Cell.GAP -> T.dp(28)
        Cell.VALUE -> T.dp(64)
        Cell.FOOTER -> T.dp(8) + lines(i, cell).size * T.sp(18f) + T.dp(6)
        Cell.HEADER -> T.dp(34)
        Cell.NOTE -> T.dp(32) + max(1, lines(i, cell).size) * T.sp(22f) + T.dp(8)
        else -> T.dp(48)
    }

    private fun lines(i: Int, cell: Cell): List<String> = noteLines.getOrPut(i) {
        val p = if (cell.kind == Cell.FOOTER) smallP else textP
        val maxW = (if (width > 0) width else resources.displayMetrics.widthPixels) - T.dp(64)
        val out = ArrayList<String>()
        for (para in cell.detail.ifEmpty { cell.text }.split('\n')) {
            var line = ""
            for (w in para.split(' ')) {
                val t = if (line.isEmpty()) w else "$line $w"
                if (p.measureText(t) <= maxW || line.isEmpty()) line = t else { out.add(line); line = w }
            }
            out.add(line)
        }
        out
    }

    fun setData(l: List<Cell>) { cells = l; noteLines.clear(); dataChanged() }

    override fun measureRows(): Float {
        noteLines.clear()
        rowCount = cells.size; rowTop = FloatArray(rowCount)
        var y = 0f
        for ((i, cl) in cells.withIndex()) { rowTop[i] = y; y += h(i, cl) }
        return y
    }

    private fun inGroup(k: Int) = k in setOf(Cell.VALUE, Cell.ACTION, Cell.DESTRUCTIVE, Cell.NAV, Cell.TOGGLE, Cell.PLAIN, Cell.NOTE, Cell.CHECK)
    override fun rowPressable(i: Int) = cells[i].tap != null && cells[i].kind != Cell.TOGGLE

    override fun drawRow(c: Canvas, i: Int, top: Float, bottom: Float) {
        val cl = cells[i]
        val l = T.dp(16); val r = width - T.dp(16)
        if (!inGroup(cl.kind)) {
            when (cl.kind) {
                Cell.FOOTER -> { var y = top + T.dp(8); for (s in lines(i, cl)) { y += T.sp(14f); c.drawText(s, l + T.dp(16), y, smallP); y += T.sp(4f) } }
                Cell.HEADER -> c.drawText(cl.text.uppercase(), l + T.dp(16), bottom - T.dp(8), smallP)
            }
            return
        }
        val first = i == 0 || !inGroup(cells[i - 1].kind)
        val last = i == cells.size - 1 || !inGroup(cells[i + 1].kind)
        val rad = T.dp(12)
        cellP.color = T.cell
        rr.set(l, top, r, bottom)
        c.save(); c.clipRect(l, top, r, bottom)
        rr.set(l, if (first) top else top - rad, r, if (last) bottom else bottom + rad)
        c.drawRoundRect(rr, rad, rad, cellP)
        if (i == pressedRow) c.drawRoundRect(rr, rad, rad, hiP)
        c.restore()
        val x = l + T.dp(16)
        val mid = (top + bottom) / 2f
        fun base(p: android.graphics.Paint, cy: Float) = cy - (p.ascent() + p.descent()) / 2f
        when (cl.kind) {
            Cell.VALUE -> {
                labelP.color = T.label
                c.drawText(cl.text, x, top + T.dp(24), labelP)
                c.drawText(ellipsize(valueP, cl.detail, r - x - T.dp(16)), x, top + T.dp(48), valueP)
            }
            Cell.ACTION, Cell.DESTRUCTIVE -> {
                textP.color = if (cl.kind == Cell.DESTRUCTIVE) T.red else if (cl.color != 0) cl.color else T.blue
                c.drawText(cl.text, x, base(textP, mid), textP)
            }
            Cell.NAV, Cell.PLAIN, Cell.CHECK -> {
                var tx = x
                if (cl.icon >= 0) {
                    switchP.color = if (cl.color != 0) cl.color else T.blue
                    rr.set(x, mid - T.dp(15), x + T.dp(30), mid + T.dp(15)); c.drawRoundRect(rr, T.dp(7), T.dp(7), switchP)
                    Icons.draw(c, cl.icon, x + T.dp(15), mid, T.dp(18), 0xFFFFFFFF.toInt()); tx += T.dp(44)
                }
                textP.color = T.label
                c.drawText(ellipsize(textP, cl.text, r - tx - T.dp(120)), tx, base(textP, mid), textP)
                var rx = r - T.dp(16)
                if (cl.kind == Cell.NAV) { Icons.draw(c, Icons.CHEVRON, rx - T.dp(4), mid, T.dp(14), T.label3); rx -= T.dp(18) }
                if (cl.kind == Cell.CHECK && cl.on) Icons.draw(c, Icons.CHECK, rx - T.dp(8), mid, T.dp(18), T.blue)
                if (cl.detail.isNotEmpty()) {
                    textP.color = T.label2
                    val d = ellipsize(textP, cl.detail, T.dp(150))
                    c.drawText(d, rx - textP.measureText(d), base(textP, mid), textP)
                }
            }
            Cell.TOGGLE -> {
                textP.color = T.label
                c.drawText(ellipsize(textP, cl.text, r - x - T.dp(80)), x, base(textP, mid), textP)
                val sw = T.dp(51); val sh = T.dp(31)
                rr.set(r - T.dp(16) - sw, mid - sh / 2, r - T.dp(16), mid + sh / 2)
                switchP.color = if (cl.on) T.green else T.fill.let { if (T.dark) 0xFF39393D.toInt() else 0xFFE9E9EA.toInt() }
                c.drawRoundRect(rr, sh / 2, sh / 2, switchP)
                val kx = if (cl.on) rr.right - sh / 2 else rr.left + sh / 2
                c.drawCircle(kx, mid, sh / 2 - T.dp(2), knobP)
            }
            Cell.NOTE -> {
                labelP.color = T.label
                c.drawText(cl.text, x, top + T.dp(24), labelP)
                textP.color = T.label
                var y = top + T.dp(32)
                for (s in lines(i, cl)) { y += T.sp(17f); c.drawText(s, x, y, textP); y += T.sp(5f) }
            }
        }
        if (!last) c.drawRect(x, bottom - T.dp(0.5f), r, bottom, sepP)
    }

    override fun onRowTap(i: Int, x: Float, y: Float) {
        val cl = cells[i]
        if (cl.kind == Cell.TOGGLE) { cl.on = !cl.on; invalidate(); performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
        cl.tap?.invoke()
    }
    override fun onRowLongPress(i: Int, x: Float, y: Float) { cells[i].hold?.invoke() }
}

/** A pushed screen with a glass back button, an optional title and right-hand button, over a CellList. */
open class CellScreen(c: Context, val main: MainActivity, val screenTitle: String) : Screen(c) {
    val list = CellList(c)
    val back = GlassButton(c, icon = Icons.BACK)
    var right: GlassButton? = null
    private val shade = TopShade(c)

    init {
        addFill(list); addView(shade); addView(back)
        back.onTap = { main.pop() }
        list.onScrolled = { s -> shade.update(s + T.dp(60), screenTitle) }
        shade.update(T.dp(60), screenTitle)
    }

    fun addRight(b: GlassButton) { right?.let { removeView(it) }; right = b; addView(b) }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        list.topPad = Ins.top + T.dp(56)
        place(list, 0, 0, w, b - t)
        place(shade, 0, 0, w, Ins.top + T.dpi(56))
        val bh = T.dpi(44)
        place(back, T.dpi(16), Ins.top + T.dpi(6), bh, bh)
        right?.let { place(it, w - T.dpi(16) - it.preferredWidth().coerceAtLeast(bh), Ins.top + T.dpi(6), it.preferredWidth().coerceAtLeast(bh), bh) }
    }
}
