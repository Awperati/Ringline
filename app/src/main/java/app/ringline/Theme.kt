package app.ringline

import android.content.Context
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue

/** Colours, sizes and type. Read once per activity start. */
object T {
    var dark = false; private set
    var density = 1f; private set
    private var ctx: Context? = null

    // Colours, set by init().
    var bg = 0; var groupedBg = 0; var cell = 0
    var label = 0; var label2 = 0; var label3 = 0
    var sep = 0; var fill = 0; var fill2 = 0
    var blue = 0; var green = 0; var red = 0; var orange = 0
    var keyFill = 0; var keyPressed = 0
    var glassTint = 0; var glassRim = 0; var shadow = 0
    var glassOn = true

    val regular: Typeface = Typeface.create(Typeface.DEFAULT, 400, false)
    val medium: Typeface = Typeface.create(Typeface.DEFAULT, 500, false)
    val semibold: Typeface = Typeface.create(Typeface.DEFAULT, 600, false)
    val bold: Typeface = Typeface.create(Typeface.DEFAULT, 700, false)
    val light: Typeface = Typeface.create(Typeface.DEFAULT, 300, false)

    fun init(c: Context) {
        ctx = c.applicationContext
        density = c.resources.displayMetrics.density
        dark = (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        glassOn = Prefs.glass(c)
        if (dark) {
            bg = 0xFF000000.toInt(); groupedBg = 0xFF000000.toInt(); cell = 0xFF1B1C20.toInt()
            label = 0xFFFFFFFF.toInt(); label2 = 0x99EBEBF5.toInt(); label3 = 0x4DEBEBF5
            sep = 0xFF36373C.toInt(); fill = 0x3D74767F; fill2 = 0x2974767F
            blue = 0xFF4C8DFF.toInt(); green = 0xFF3ACF6A.toInt(); red = 0xFFFF5A50.toInt()
            orange = 0xFFFFA42E.toInt()
            keyFill = 0xFF303136.toInt(); keyPressed = 0xFF6E7076.toInt()
            glassTint = 0x8C1B1C20.toInt(); glassRim = 0x33FFFFFF; shadow = 0x66000000
        } else {
            bg = 0xFFFFFFFF.toInt(); groupedBg = 0xFFF1F2F6.toInt(); cell = 0xFFFFFFFF.toInt()
            label = 0xFF000000.toInt(); label2 = 0x993C3C43.toInt(); label3 = 0x4D3C3C43
            sep = 0xFFC8C9CE.toInt(); fill = 0x1F74767F; fill2 = 0x1474767F
            blue = 0xFF2F7BF6.toInt(); green = 0xFF2DBE60.toInt(); red = 0xFFF2453D.toInt()
            orange = 0xFFF5961B.toInt()
            keyFill = 0xFFE3E4E8.toInt(); keyPressed = 0xFFBBBDC3.toInt()
            glassTint = 0x99FFFFFF.toInt(); glassRim = 0x99FFFFFF.toInt(); shadow = 0x26000000
        }
    }

    fun dp(v: Float) = v * density
    fun dp(v: Int) = v * density
    fun dpi(v: Int) = (v * density + 0.5f).toInt()
    fun sp(v: Float): Float {
        val c = ctx ?: return v * density
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, c.resources.displayMetrics)
    }

    fun text(size: Float, face: Typeface = regular, color: Int = label): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textSize = sp(size); typeface = face; this.color = color
        }

    fun fillPaint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
}
