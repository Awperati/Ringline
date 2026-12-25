package app.ringline

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * Icons drawn for this project on a 24-unit grid. No icon font, no bitmaps.
 * Paths are built once. Drawing allocates nothing.
 */
object Icons {
    const val PHONE = 0
    const val END = 1
    const val PERSON = 2
    const val KEYPAD = 3
    const val SEARCH = 4
    const val FILTER = 5
    const val PLUS = 6
    const val BACKSPACE = 7
    const val INFO = 8
    const val MUTE = 9
    const val SPEAKER = 10
    const val VIDEO = 11
    const val MORE = 12
    const val MESSAGE = 13
    const val MAIL = 14
    const val CLOCK = 15
    const val TRASH = 16
    const val STAR = 17
    const val VOICEMAIL = 18
    const val BACK = 19
    const val CHECK = 20
    const val PAUSE = 21
    const val MERGE = 22
    const val SWAP = 23
    const val BLUETOOTH = 24
    const val HANDSET = 25
    const val OUTGOING = 26
    const val BLOCK = 27
    const val PLAY = 28
    const val SHARE = 29
    const val CLOSE = 30
    const val COPY = 31
    const val PERSON_ADD = 32
    const val CALLS = 33
    const val CHEVRON = 34
    const val COUNT = 35

    private val fills = arrayOfNulls<Path>(COUNT)
    private val strokes = arrayOfNulls<Path>(COUNT)
    private val strokeW = FloatArray(COUNT) { 2f }
    private val fp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val r = RectF()

    init { build() }

    /** Draw icon [id] centred on (cx, cy), [size] px across the 24-unit grid. */
    fun draw(c: Canvas, id: Int, cx: Float, cy: Float, size: Float, color: Int, alpha: Int = 255) {
        val s = size / 24f
        c.save()
        c.translate(cx - size / 2f, cy - size / 2f)
        c.scale(s, s)
        fills[id]?.let { fp.color = color; fp.alpha = alpha * (color ushr 24) / 255; c.drawPath(it, fp) }
        strokes[id]?.let {
            sp.color = color; sp.alpha = alpha * (color ushr 24) / 255
            sp.strokeWidth = strokeW[id]; c.drawPath(it, sp)
        }
        c.restore()
    }

    private fun handset(p: Path, rotate: Float) {
        // Vertical handset: earpiece on top, mouthpiece below, body curving on the left.
        val h = Path()
        h.addRoundRect(RectF(10.5f, 2f, 18f, 7.6f), 2.6f, 2.6f, Path.Direction.CW)
        h.addRoundRect(RectF(10.5f, 16.4f, 18f, 22f), 2.6f, 2.6f, Path.Direction.CW)
        val body = Path().apply { moveTo(12.6f, 4.6f); quadTo(3.2f, 12f, 12.6f, 19.4f) }
        val bp = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 4.6f; strokeCap = Paint.Cap.ROUND }
        val outline = Path(); bp.getFillPath(body, outline)
        h.op(outline, Path.Op.UNION)
        val m = android.graphics.Matrix(); m.setRotate(rotate, 12f, 12f)
        h.transform(m)
        p.addPath(h)
    }

    private fun build() {
        fills[PHONE] = Path().also { handset(it, -40f) }
        fills[CALLS] = Path().also { handset(it, -40f) }
        fills[END] = Path().also { handset(it, 90f) }

        fills[PERSON] = Path().apply {
            addCircle(12f, 7.6f, 4.4f, Path.Direction.CW)
            moveTo(3.5f, 21.5f); cubicTo(3.5f, 15.6f, 7.6f, 13.6f, 12f, 13.6f)
            cubicTo(16.4f, 13.6f, 20.5f, 15.6f, 20.5f, 21.5f); close()
        }
        fills[PERSON_ADD] = Path().apply {
            addCircle(10f, 7.6f, 4.2f, Path.Direction.CW)
            moveTo(2f, 21.5f); cubicTo(2f, 15.6f, 5.8f, 13.6f, 10f, 13.6f)
            cubicTo(14.2f, 13.6f, 18f, 15.6f, 18f, 21.5f); close()
        }
        strokes[PERSON_ADD] = Path().apply { moveTo(20f, 6f); lineTo(20f, 12f); moveTo(17f, 9f); lineTo(23f, 9f) }

        fills[KEYPAD] = Path().apply {
            for (row in 0..3) for (col in 0..2) {
                if (row == 3 && col != 1) continue
                addCircle(5.5f + col * 6.5f, 3.6f + row * 5.6f, 2.3f, Path.Direction.CW)
            }
        }
        strokes[SEARCH] = Path().apply { addCircle(10.4f, 10.4f, 6.6f, Path.Direction.CW); moveTo(15.4f, 15.4f); lineTo(20.6f, 20.6f) }
        strokeW[SEARCH] = 2.4f
        strokes[FILTER] = Path().apply {
            moveTo(4f, 7f); lineTo(20f, 7f); moveTo(7f, 12f); lineTo(17f, 12f); moveTo(10f, 17f); lineTo(14f, 17f)
        }
        strokeW[FILTER] = 2.2f
        strokes[PLUS] = Path().apply { moveTo(12f, 4.5f); lineTo(12f, 19.5f); moveTo(4.5f, 12f); lineTo(19.5f, 12f) }
        strokeW[PLUS] = 2.2f
        fills[BACKSPACE] = Path().apply {
            moveTo(9f, 4.5f); lineTo(19.5f, 4.5f)
            quadTo(22.5f, 4.5f, 22.5f, 7.5f); lineTo(22.5f, 16.5f); quadTo(22.5f, 19.5f, 19.5f, 19.5f)
            lineTo(9f, 19.5f); quadTo(8f, 19.5f, 7.2f, 18.6f); lineTo(1.6f, 12.8f)
            quadTo(1f, 12f, 1.6f, 11.2f); lineTo(7.2f, 5.4f); quadTo(8f, 4.5f, 9f, 4.5f); close()
            val x = Path().apply { moveTo(11f, 8.6f); lineTo(17.6f, 15.4f); moveTo(17.6f, 8.6f); lineTo(11f, 15.4f) }
            val o = Path(); Paint().apply { style = Paint.Style.STROKE; strokeWidth = 2f; strokeCap = Paint.Cap.ROUND }.getFillPath(x, o)
            op(o, Path.Op.DIFFERENCE)
        }
        fills[INFO] = Path().apply {
            addCircle(12f, 12f, 10f, Path.Direction.CW)
            val i = Path().apply {
                addCircle(12f, 7.4f, 1.4f, Path.Direction.CW)
                addRoundRect(RectF(10.9f, 10f, 13.1f, 17.6f), 1.1f, 1.1f, Path.Direction.CW)
            }
            op(i, Path.Op.DIFFERENCE)
        }
        fills[MUTE] = Path().apply {
            addRoundRect(RectF(8.6f, 2f, 15.4f, 14.5f), 3.4f, 3.4f, Path.Direction.CW)
        }
        strokes[MUTE] = Path().apply {
            moveTo(5.5f, 11f); quadTo(5.5f, 18f, 12f, 18f); quadTo(18.5f, 18f, 18.5f, 11f)
            moveTo(12f, 18f); lineTo(12f, 22f); moveTo(8.5f, 22f); lineTo(15.5f, 22f)
        }
        fills[SPEAKER] = Path().apply {
            moveTo(2.5f, 9f); lineTo(6.5f, 9f); lineTo(11.5f, 4.2f); lineTo(11.5f, 19.8f); lineTo(6.5f, 15f); lineTo(2.5f, 15f); close()
        }
        strokes[SPEAKER] = Path().apply {
            arcTo(RectF(9f, 7.5f, 18f, 16.5f), -50f, 100f, true)
            arcTo(RectF(8f, 3.5f, 22f, 20.5f), -52f, 104f, true)
        }
        fills[VIDEO] = Path().apply {
            addRoundRect(RectF(1.5f, 5.5f, 16f, 18.5f), 3.2f, 3.2f, Path.Direction.CW)
            moveTo(17.5f, 10.4f); lineTo(22.5f, 7f); lineTo(22.5f, 17f); lineTo(17.5f, 13.6f); close()
        }
        fills[MORE] = Path().apply {
            addCircle(5f, 12f, 2.2f, Path.Direction.CW); addCircle(12f, 12f, 2.2f, Path.Direction.CW); addCircle(19f, 12f, 2.2f, Path.Direction.CW)
        }
        fills[MESSAGE] = Path().apply {
            addOval(RectF(1.5f, 3f, 22.5f, 19f), Path.Direction.CW)
            moveTo(5f, 15f); quadTo(5f, 20f, 2.2f, 21.8f); quadTo(7.6f, 21.6f, 10f, 18.4f); close()
        }
        fills[MAIL] = Path().apply {
            addRoundRect(RectF(1.5f, 4.5f, 22.5f, 19.5f), 2.6f, 2.6f, Path.Direction.CW)
            val v = Path().apply { moveTo(2.5f, 6.5f); lineTo(12f, 13.4f); lineTo(21.5f, 6.5f) }
            val o = Path(); Paint().apply { style = Paint.Style.STROKE; strokeWidth = 1.6f; strokeJoin = Paint.Join.ROUND }.getFillPath(v, o)
            op(o, Path.Op.DIFFERENCE)
        }
        strokes[CLOCK] = Path().apply { addCircle(12f, 12f, 9.2f, Path.Direction.CW); moveTo(12f, 6.5f); lineTo(12f, 12f); lineTo(16f, 14.5f) }
        fills[TRASH] = Path().apply {
            addRoundRect(RectF(5.5f, 7f, 18.5f, 21.5f), 2f, 2f, Path.Direction.CW)
            addRoundRect(RectF(3f, 4f, 21f, 6f), 1f, 1f, Path.Direction.CW)
            addRoundRect(RectF(9f, 2f, 15f, 4.4f), 1f, 1f, Path.Direction.CW)
        }
        fills[STAR] = Path().apply {
            for (i in 0 until 10) {
                val a = Math.toRadians((-90 + i * 36).toDouble())
                val rr = if (i % 2 == 0) 10.5f else 4.6f
                val x = 12f + rr * Math.cos(a).toFloat(); val y = 12.6f + rr * Math.sin(a).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        strokes[VOICEMAIL] = Path().apply {
            addCircle(6.5f, 12f, 4.3f, Path.Direction.CW); addCircle(17.5f, 12f, 4.3f, Path.Direction.CW)
            moveTo(6.5f, 16.3f); lineTo(17.5f, 16.3f)
        }
        strokeW[VOICEMAIL] = 2.2f
        strokes[BACK] = Path().apply { moveTo(15f, 3.5f); lineTo(6.5f, 12f); lineTo(15f, 20.5f) }
        strokeW[BACK] = 2.6f
        strokes[CHEVRON] = Path().apply { moveTo(9f, 3.5f); lineTo(17.5f, 12f); lineTo(9f, 20.5f) }
        strokeW[CHEVRON] = 2.6f
        strokes[CHECK] = Path().apply { moveTo(4f, 12.5f); lineTo(9.5f, 18f); lineTo(20f, 6f) }
        strokeW[CHECK] = 2.4f
        fills[PAUSE] = Path().apply {
            addRoundRect(RectF(6f, 4f, 10f, 20f), 1.4f, 1.4f, Path.Direction.CW)
            addRoundRect(RectF(14f, 4f, 18f, 20f), 1.4f, 1.4f, Path.Direction.CW)
        }
        fills[PLAY] = Path().apply { moveTo(7f, 3.6f); lineTo(20.5f, 12f); lineTo(7f, 20.4f); close() }
        strokes[MERGE] = Path().apply {
            moveTo(5f, 3f); lineTo(5f, 8f); quadTo(5f, 12f, 12f, 14f); lineTo(12f, 21f)
            moveTo(19f, 3f); lineTo(19f, 8f); quadTo(19f, 12f, 12f, 14f)
        }
        strokes[SWAP] = Path().apply {
            moveTo(3f, 8f); lineTo(20f, 8f); moveTo(16f, 4f); lineTo(20f, 8f); lineTo(16f, 12f)
            moveTo(21f, 16f); lineTo(4f, 16f); moveTo(8f, 12f); lineTo(4f, 16f); lineTo(8f, 20f)
        }
        strokes[BLUETOOTH] = Path().apply {
            moveTo(6f, 7f); lineTo(17f, 16.5f); lineTo(12f, 21f); lineTo(12f, 3f); lineTo(17f, 7.5f); lineTo(6f, 17f)
        }
        strokes[HANDSET] = Path().apply {
            addRoundRect(RectF(6.5f, 1.8f, 17.5f, 22.2f), 3f, 3f, Path.Direction.CW)
            moveTo(10.5f, 4.8f); lineTo(13.5f, 4.8f)
        }
        strokes[OUTGOING] = Path().apply { moveTo(6f, 18f); lineTo(18f, 6f); moveTo(9f, 6f); lineTo(18f, 6f); lineTo(18f, 15f) }
        strokeW[OUTGOING] = 2.6f
        strokes[BLOCK] = Path().apply { addCircle(12f, 12f, 9f, Path.Direction.CW); moveTo(5.6f, 5.6f); lineTo(18.4f, 18.4f) }
        strokes[SHARE] = Path().apply {
            moveTo(12f, 2.5f); lineTo(12f, 15f); moveTo(7.5f, 7f); lineTo(12f, 2.5f); lineTo(16.5f, 7f)
            moveTo(8f, 10f); lineTo(5.5f, 10f); lineTo(5.5f, 21.5f); lineTo(18.5f, 21.5f); lineTo(18.5f, 10f); lineTo(16f, 10f)
        }
        strokes[CLOSE] = Path().apply { moveTo(5.5f, 5.5f); lineTo(18.5f, 18.5f); moveTo(18.5f, 5.5f); lineTo(5.5f, 18.5f) }
        strokeW[CLOSE] = 2.4f
        strokes[COPY] = Path().apply {
            addRoundRect(RectF(8f, 8f, 21f, 21f), 2.4f, 2.4f, Path.Direction.CW)
            moveTo(16f, 4.5f); quadTo(16f, 3f, 14f, 3f); lineTo(5f, 3f); quadTo(3f, 3f, 3f, 5f); lineTo(3f, 14f); quadTo(3f, 16f, 5f, 16f)
        }
        r.setEmpty()
    }
}
