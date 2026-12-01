package com.example.pixellauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * «Куб настройки» — нижняя панель стилей:
 *  • Стиль окон (папки, док, панели): монохром / размытие / небо / время
 *  • Стиль и размер иконок (два ползунка) и цветные / монохромные иконки
 * Рабочий стол остаётся виден сверху, окна меняются сразу, иконки — после отпускания ползунка.
 */
class CubeSheet(ctx: Context, private val host: Host) : FrameLayout(ctx) {

    interface Host {
        fun onWindowStyle(style: Int)
        fun onIconsChanged(commit: Boolean)
        fun onIconSize(v: Int) // размер иконок: применяется сразу, без перезагрузки
        fun close()
    }

    private val u = resources.displayMetrics.widthPixels / 768f
    private fun px(v: Float) = (v * u).toInt()

    private val navH: Int = run {
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        if (id > 0) resources.getDimensionPixelSize(id) else 0
    }
    private val TEXT = Color.parseColor("#1B1B1F")
    private val SUB = Color.parseColor("#3C3C46")
    private val PILL = Color.parseColor("#D3DCF5")
    private val ACCENT = Color.parseColor("#5B8DEF")

    private var winStyle = Prefs.getInt(ctx, Prefs.WIN_STYLE, 1)
    private val styleLabels = ArrayList<TextView>()
    private val previews = ArrayList<IconPreviewView>()
    private var styleV = Prefs.getInt(ctx, Prefs.ICON_STYLE, 38)
    private var sizeV = Prefs.getInt(ctx, Prefs.ICON_SIZE, 52)
    private var mono = Prefs.get(ctx, Prefs.ICON_MONO, false)

    init {
        isClickable = true
        setOnClickListener { host.close() } // тап по свободному месту закрывает панель
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(windowCard(), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = px(14f) })
        row.addView(rightColumn(), LinearLayout.LayoutParams(0, -2, 1.05f))
        addView(
            row,
            LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(px(14f), 0, px(14f), navH + px(28f)) }
        )
    }

    private fun cardBox(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        isClickable = true // касания внутри карточки не закрывают панель
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#F0E9EDF9"))
            cornerRadius = px(40f).toFloat()
        }
        setPadding(px(30f), px(30f), px(30f), px(30f))
    }

    private fun title(text: String) = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 38f * u)
        setTextColor(TEXT)
    }

    private fun small(text: String, color: Int = SUB) = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 30f * u)
        setTextColor(color)
        gravity = Gravity.CENTER
    }

    // ---- стиль окон ----

    private fun windowCard(): View {
        val card = cardBox()
        card.addView(title("Стиль окон"))
        val names = arrayOf("Монохром", "Размытие", "Небо", "Время")
        for (r in 0 until 2) {
            val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until 2) {
                val i = r * 2 + c
                val item = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    isClickable = true
                }
                item.addView(CubeIconView(context, i), LinearLayout.LayoutParams(px(128f), px(128f)))
                val tv = small(names[i]).apply { setPadding(px(18f), px(6f), px(18f), px(6f)) }
                item.addView(tv, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(10f) })
                item.setOnClickListener { selectStyle(i) }
                styleLabels.add(tv)
                line.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
            }
            card.addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(if (r == 0) 24f else 30f) })
        }
        refreshStyle()
        return card
    }

    private fun selectStyle(i: Int) {
        winStyle = i
        Prefs.setInt(context, Prefs.WIN_STYLE, i)
        refreshStyle()
        host.onWindowStyle(i)
    }

    private fun refreshStyle() {
        styleLabels.forEachIndexed { i, tv ->
            tv.background = if (i == winStyle) GradientDrawable().apply {
                setColor(PILL)
                cornerRadius = px(30f).toFloat()
            } else null
        }
    }

    // ---- иконки ----

    private fun rightColumn(): View {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val a = cardBox()
        a.addView(title("Стиль и размер иконок"))
        val s1 = CubeSlider(context, Color.parseColor("#FF8A3D")) { IconStyle.styleLabel(it) }.apply { value = styleV }
        val s2 = CubeSlider(context, ACCENT) { IconStyle.sizeLabel(it) }.apply { value = sizeV }
        s1.onChange = { v, commit ->
            styleV = v
            Prefs.setInt(context, Prefs.ICON_STYLE, v)
            updatePreviews()
            if (commit) host.onIconsChanged(true)
        }
        s2.onChange = { v, _ ->
            sizeV = v
            Prefs.setInt(context, Prefs.ICON_SIZE, v)
            updatePreviews()
            host.onIconSize(v)
        }
        a.addView(s1, LinearLayout.LayoutParams(-1, px(112f)).apply { topMargin = px(22f) })
        a.addView(s2, LinearLayout.LayoutParams(-1, px(112f)).apply { topMargin = px(16f) })
        col.addView(a, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(14f) })

        // цветные / монохромные иконки
        val b = cardBox()
        val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for (m in 0 until 2) {
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
            }
            val pv = IconPreviewView(context, m == 1)
            previews.add(pv)
            item.addView(pv, LinearLayout.LayoutParams(px(130f), px(130f)))
            item.addView(small(if (m == 0) "Цветные" else "Монохром"), LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(8f) })
            item.setOnClickListener {
                mono = m == 1
                Prefs.set(context, Prefs.ICON_MONO, mono)
                updatePreviews()
                host.onIconsChanged(true)
            }
            line.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
        }
        b.addView(line)

        // убрать белую подложку у иконок
        val sw = Switch(context).apply { isChecked = Prefs.get(context, Prefs.ICON_NOBG, false) }
        val swLabel = TextView(context).apply {
            text = "Без белой подложки"
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 30f * u)
            setTextColor(TEXT)
        }
        val swRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        swRow.addView(swLabel, LinearLayout.LayoutParams(0, -2, 1f))
        swRow.addView(sw)
        sw.setOnCheckedChangeListener { _, v ->
            Prefs.set(context, Prefs.ICON_NOBG, v)
            host.onIconsChanged(true)
        }
        b.addView(swRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(18f) })
        col.addView(b, LinearLayout.LayoutParams(-1, -2))
        updatePreviews()
        return col
    }

    private fun updatePreviews() {
        previews.forEach { it.style = styleV; it.size = sizeV; it.chosen = (it.mono == mono); it.invalidate() }
    }
}

/** Объёмный кубик-значок стиля окон. */
private class CubeIconView(ctx: Context, private val kind: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private fun face(c: Canvas, color: Int, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, x4: Float, y4: Float) {
        path.reset()
        path.moveTo(x1, y1)
        path.lineTo(x2, y2)
        path.lineTo(x3, y3)
        path.lineTo(x4, y4)
        path.close()
        p.color = color
        c.drawPath(path, p)
    }

    private fun cube(c: Canvas, cx: Float, cy: Float, r: Float, top: Int, left: Int, right: Int) {
        val dx = r * 0.866f
        face(c, top, cx, cy - r, cx + dx, cy - r / 2, cx, cy, cx - dx, cy - r / 2)
        face(c, left, cx - dx, cy - r / 2, cx, cy, cx, cy + r, cx - dx, cy + r / 2)
        face(c, right, cx, cy, cx + dx, cy - r / 2, cx + dx, cy + r / 2, cx, cy + r)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) * 0.44f
        when (kind) {
            0 -> { // монохром: серая оправа и голубой кубик внутри
                val dx = r * 0.866f
                p.shader = LinearGradient(cx - dx, cy - r, cx + dx, cy + r, Color.parseColor("#C4C7D0"), Color.parseColor("#8E92A0"), Shader.TileMode.CLAMP)
                path.reset()
                path.moveTo(cx, cy - r); path.lineTo(cx + dx, cy - r / 2); path.lineTo(cx + dx, cy + r / 2)
                path.lineTo(cx, cy + r); path.lineTo(cx - dx, cy + r / 2); path.lineTo(cx - dx, cy - r / 2); path.close()
                c.drawPath(path, p)
                p.shader = null
                cube(c, cx, cy, r * 0.6f, Color.parseColor("#BFDDFF"), Color.parseColor("#6FAEF7"), Color.parseColor("#3F82E3"))
            }
            1 -> cube(c, cx, cy, r, Color.parseColor("#8FF0F5"), Color.parseColor("#4FC3E8"), Color.parseColor("#A68BF0")) // размытие
            2 -> { // небо: бледное стекло с каплями
                cube(c, cx, cy, r, Color.parseColor("#E8F4FF"), Color.parseColor("#BBD9F7"), Color.parseColor("#93BCEB"))
                p.color = Color.argb(150, 255, 255, 255)
                c.drawCircle(cx - r * 0.3f, cy + r * 0.1f, r * 0.09f, p)
                c.drawCircle(cx + r * 0.25f, cy + r * 0.35f, r * 0.07f, p)
                c.drawCircle(cx - r * 0.05f, cy - r * 0.3f, r * 0.06f, p)
            }
            else -> cube(c, cx, cy, r, Color.parseColor("#FFB074"), Color.parseColor("#FF8FA8"), Color.parseColor("#8E7BE8")) // время
        }
    }
}

/** Превью иконки с текущим скруглением и размером; цветная или монохромная. */
private class IconPreviewView(ctx: Context, val mono: Boolean) : View(ctx) {
    var style = 38
    var size = 52
    var chosen = false // не называем selected: конфликт с View.setSelected

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        rect.set(0f, 0f, w, h)
        p.style = Paint.Style.FILL
        p.color = Color.parseColor("#F4F6FC")
        c.drawRoundRect(rect, w * 0.28f, w * 0.28f, p)
        if (chosen) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = w * 0.045f
            p.color = Color.parseColor("#5B8DEF")
            rect.inset(w * 0.03f, w * 0.03f)
            c.drawRoundRect(rect, w * 0.26f, w * 0.26f, p)
            p.style = Paint.Style.FILL
        }
        val s = w * (0.40f + 0.38f * size / 100f)
        val rad = s * IconStyle.radiusOf(style)
        val cx = w / 2f
        val cy = h / 2f
        rect.set(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f)
        if (mono) {
            p.color = Color.parseColor("#D9DBE1")
            c.drawRoundRect(rect, rad, rad, p)
            // «голова робота»
            p.color = Color.parseColor("#8E92A0")
            rect.set(cx - s * 0.26f, cy - s * 0.22f, cx + s * 0.26f, cy + s * 0.3f)
            c.drawRoundRect(rect, s * 0.12f, s * 0.12f, p)
            p.color = Color.parseColor("#D9DBE1")
            c.drawCircle(cx - s * 0.11f, cy + s * 0.02f, s * 0.045f, p)
            c.drawCircle(cx + s * 0.11f, cy + s * 0.02f, s * 0.045f, p)
        } else {
            p.shader = LinearGradient(
                cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f,
                Color.parseColor("#FF9A5C"), Color.parseColor("#6C8BEF"), Shader.TileMode.CLAMP
            )
            c.drawRoundRect(rect, rad, rad, p)
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = s * 0.1f
            p.color = Color.WHITE
            c.drawCircle(cx, cy, s * 0.22f, p)
            p.style = Paint.Style.FILL
            c.drawCircle(cx + s * 0.22f, cy - s * 0.22f, s * 0.05f, p)
        }
    }
}

/** Ползунок в стиле «объёмной» кнопки: выпуклая ручка с цветной точкой и подпись значения. */
private class CubeSlider(
    ctx: Context,
    private val dotColor: Int,
    private val labelOf: (Int) -> String
) : View(ctx) {

    var value = 0
        set(v) {
            field = v.coerceIn(0, 100)
            invalidate()
        }
    var onChange: (Int, Boolean) -> Unit = { _, _ -> }

    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val thumb = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8E94A8") }
    private val rect = RectF()

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null) // нужно для мягкой тени
        isClickable = true
    }

    private fun pad() = height * 0.12f
    private fun thumbSize() = height * 0.76f

    private fun setFromX(x: Float) {
        val range = width - 2 * pad() - thumbSize()
        if (range <= 0f) return
        value = (((x - pad() - thumbSize() / 2f) / range).coerceIn(0f, 1f) * 100f).roundToInt()
        onChange(value, false)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                setFromX(e.x)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                setFromX(e.x)
                return true
            }
            MotionEvent.ACTION_UP -> {
                setFromX(e.x)
                onChange(value, true)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                onChange(value, true)
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = pad()
        val t = thumbSize()

        rect.set(0f, 0f, w, h)
        track.style = Paint.Style.FILL
        track.color = Color.parseColor("#F7F8FD")
        c.drawRoundRect(rect, h * 0.32f, h * 0.32f, track)
        track.style = Paint.Style.STROKE
        track.strokeWidth = h * 0.02f
        track.color = Color.parseColor("#DCE1F0")
        c.drawRoundRect(rect, h * 0.32f, h * 0.32f, track)

        // направляющая
        line.color = Color.parseColor("#D5D9E6")
        line.strokeWidth = h * 0.07f
        c.drawLine(pad * 1.4f, h * 0.64f, w - pad * 1.4f, h * 0.64f, line)

        // подпись с противоположной от ручки стороны
        text.textSize = h * 0.23f
        if (value < 50) {
            text.textAlign = Paint.Align.RIGHT
            c.drawText(labelOf(value), w - pad * 1.4f, h * 0.38f, text)
        } else {
            text.textAlign = Paint.Align.LEFT
            c.drawText(labelOf(value), pad * 1.4f, h * 0.38f, text)
        }

        // ручка
        val x0 = pad + value / 100f * (w - 2 * pad - t)
        rect.set(x0, (h - t) / 2f, x0 + t, (h + t) / 2f)
        thumb.color = Color.WHITE
        thumb.setShadowLayer(h * 0.09f, 0f, h * 0.04f, Color.argb(85, 40, 50, 90))
        c.drawRoundRect(rect, t * 0.3f, t * 0.3f, thumb)
        thumb.clearShadowLayer()
        thumb.color = dotColor
        c.drawCircle(rect.centerX(), rect.centerY(), t * 0.16f, thumb)
    }
}
