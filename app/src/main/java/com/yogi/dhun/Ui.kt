package com.yogi.dhun

import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

object C {
    const val BG = 0xFF1A120C.toInt()
    const val CARD = 0xFF2A1D14.toInt()
    const val CARD2 = 0xFF3A2a1D.toInt()
    const val TEXT = 0xFFFFF4E6.toInt()
    const val SUB = 0xFFC2A98E.toInt()
    const val ACCENT = 0xFFFF9F1C.toInt()
    const val RED = 0xFFFF5A5F.toInt()
    const val GREEN = 0xFF7BD88F.toInt()
}

object Store {
    private lateinit var sp: SharedPreferences
    fun init(ctx: Context) {
        if (!::sp.isInitialized) sp = ctx.applicationContext.getSharedPreferences("yogidhun", Context.MODE_PRIVATE)
    }
    fun str(k: String, d: String = ""): String = sp.getString(k, d) ?: d
    fun setStr(k: String, v: String) { sp.edit().putString(k, v).apply() }
    fun bool(k: String, d: Boolean): Boolean = sp.getBoolean(k, d)
    fun setBool(k: String, v: Boolean) { sp.edit().putBoolean(k, v).apply() }
    fun int(k: String, d: Int): Int = sp.getInt(k, d)
    fun setInt(k: String, v: Int) { sp.edit().putInt(k, v).apply() }
    fun long(k: String, d: Long): Long = sp.getLong(k, d)
    fun setLong(k: String, v: Long) { sp.edit().putLong(k, v).apply() }
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density

fun rounded(color: Int, radius: Float, strokeW: Int = 0, strokeColor: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (strokeW > 0) setStroke(strokeW, strokeColor)
    }

fun Context.ripple(color: Int, radiusDp: Float): RippleDrawable =
    RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), rounded(color, dpf(radiusDp)), null)

fun Context.label(s: CharSequence, size: Float = 15f, color: Int = C.TEXT, bold: Boolean = false): TextView =
    TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

fun Context.vbox(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.hbox(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun <T : View> T.lin(w: Int = MATCH, h: Int = WRAP, weight: Float = 0f, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0): T {
    layoutParams = LinearLayout.LayoutParams(w, h, weight).also { it.setMargins(l, t, r, b) }
    return this
}

fun Context.card(color: Int = C.CARD): LinearLayout = vbox().apply {
    background = rounded(color, dpf(20f))
    setPadding(dp(16), dp(14), dp(16), dp(14))
    layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).also { it.setMargins(dp(14), dp(6), dp(14), dp(6)) }
}

fun Context.chip(s: String, selected: Boolean, onClick: () -> Unit): TextView =
    label(s, 16f, if (selected) Color.BLACK else C.TEXT, selected).apply {
        gravity = Gravity.CENTER
        background = ripple(if (selected) C.ACCENT else C.CARD2, 14f)
        setPadding(dp(16), dp(10), dp(16), dp(10))
        setOnClickListener { onClick() }
    }.lin(WRAP, WRAP, r = dp(8))

fun Context.button(s: String, color: Int = C.ACCENT, textColor: Int = Color.BLACK, onClick: () -> Unit): TextView =
    label(s, 16f, textColor, true).apply {
        gravity = Gravity.CENTER
        background = ripple(color, 16f)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        setOnClickListener { onClick() }
    }

fun Context.toast(s: String) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show() }

/** "3:07" or "1:02:45" */
fun mmss(ms: Long): String {
    val t = (if (ms < 0) 0 else ms) / 1000
    val h = t / 3600
    val m = (t % 3600) / 60
    val s = t % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

/** Round button with a drawn icon, so it looks the same on every phone (no emoji fonts). */
class IconBtn(ctx: Context, kind: Int, private val fg: Int, bg: Int) : View(ctx) {
    companion object {
        const val PLAY = 0
        const val PAUSE = 1
        const val NEXT = 2
        const val PREV = 3
    }

    var kind: Int = kind
        set(v) { if (field != v) { field = v; invalidate() } }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()

    init {
        val oval = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bg) }
        background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), oval, null)
    }

    private fun tri(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, c: Canvas) {
        path.reset()
        path.moveTo(x1, y1); path.lineTo(x2, y2); path.lineTo(x3, y3); path.close()
        c.drawPath(path, paint)
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        paint.color = fg
        val w = width.toFloat()
        c.save()
        // icons are designed on a 24 x 24 grid and fill the middle 55% of the button
        c.translate(w * 0.225f, height * 0.225f)
        c.scale(w * 0.55f / 24f, height * 0.55f / 24f)
        when (kind) {
            PLAY -> tri(8f, 4f, 8f, 20f, 20f, 12f, c)
            PAUSE -> { c.drawRect(5f, 4f, 10f, 20f, paint); c.drawRect(14f, 4f, 19f, 20f, paint) }
            NEXT -> { tri(4f, 5f, 4f, 19f, 15f, 12f, c); c.drawRect(17f, 5f, 20f, 19f, paint) }
            else -> { tri(20f, 5f, 20f, 19f, 9f, 12f, c); c.drawRect(4f, 5f, 7f, 19f, paint) }
        }
        c.restore()
    }
}
