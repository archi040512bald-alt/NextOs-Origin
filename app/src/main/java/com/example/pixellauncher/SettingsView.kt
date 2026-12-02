package com.example.pixellauncher

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import kotlin.math.min

/** Простые настройки лаунчера (SharedPreferences). */
object Prefs {
    const val ANIM = "anim_launch"
    const val DOCK_PLATE = "dock_plate"
    const val ANIM_PAUSE = "anim_pause"   // 0..100 → 0..1000 мс
    const val ANIM_HEAVY = "anim_heavy"   // 0..100 → тяжесть 0..100%
    const val ANIM_SPEED = "anim_speed"   // 0..100 → ×0.5 … ×2.0 (50 = ×1.0)
    const val ANIM_RADIUS = "anim_radius" // 0..100 → скругление (50 = как на референсе)
    const val WIN_STYLE = "win_style"     // куб настроек: стиль окон 0..3 (1 = размытие)
    const val ICON_STYLE = "icon_style"   // 0..100 → скругление иконок
    const val ICON_SIZE = "icon_size"     // 0..100 → размер иконок
    const val ICON_MONO = "icon_mono"     // монохромные иконки
    const val ICON_NOBG = "icon_nobg"     // убрать белую подложку у иконок
    const val ANIM_ZOOM = "anim_zoom"     // 0..100 → зум карточки, % (100 = вырастает из иконки)
    const val ANIM_W = "anim_w"           // 0..100 → ширина карточки в момент появления, % (56 = как на референсе)
    const val ANIM_H = "anim_h"           // 0..100 → высота карточки в момент появления, % (31 = как на референсе)

    private fun p(ctx: Context) = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    fun get(ctx: Context, key: String, def: Boolean) = p(ctx).getBoolean(key, def)
    fun set(ctx: Context, key: String, v: Boolean) = p(ctx).edit().putBoolean(key, v).apply()
    fun getInt(ctx: Context, key: String, def: Int) = p(ctx).getInt(key, def)
    fun setInt(ctx: Context, key: String, v: Int) = p(ctx).edit().putInt(key, v).apply()
}

/**
 * Экран «Настройки»: большой заголовок, поиск, карточки с цветными иконками.
 * Открывается из меню режима редактирования (кнопка «Настройки»).
 * Размеры заданы в долях ширины экрана (эталон 768 px).
 */
class SettingsView(ctx: Context, private val host: Host) : FrameLayout(ctx) {

    interface Host {
        fun pickWallpaper()
        fun resetLayout()
        fun openLocale()
        fun openHomeSettings()
        fun onSettingChanged()
    }

    private class Entry(val title: String, val kind: Int, val page: () -> View)

    private val u = resources.displayMetrics.widthPixels / 768f
    private val stack = ArrayList<View>()

    private val BG = Color.parseColor("#F8F9FC")
    private val CARD = Color.parseColor("#EFEFF4")
    private val PILL = Color.parseColor("#E9E9EF")
    private val TEXT = Color.parseColor("#111111")
    private val GRAY = Color.parseColor("#8E8E93")
    private val DIV = Color.parseColor("#DADADF")
    private val ABOUT_BG = Color.parseColor("#F1F1F9")
    private val LABEL_GRAY = Color.parseColor("#8A8A98")
    private val RED = Color.parseColor("#E5383B")
    private val ACCENT = Color.parseColor("#1E88E5")

    private val statusH: Int = run {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        if (id > 0) resources.getDimensionPixelSize(id) else (24 * resources.displayMetrics.density).toInt()
    }
    private val navH: Int = run {
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    init {
        setBackgroundColor(BG)
        isClickable = true
        val first = mainPage()
        stack.add(first)
        addView(first, LayoutParams(-1, -1))
    }

    private fun px(v: Float) = (v * u).toInt()

    private fun lp(w: Int, h: Int) = LinearLayout.LayoutParams(w, h)

    private fun cardLp() = lp(-1, -2).apply { setMargins(px(44f), 0, px(44f), px(34f)) }

    // ---- навигация ----

    /** true — обработали сами (вернулись на уровень выше), false — экран нужно закрыть. */
    fun handleBack(): Boolean {
        if (stack.size <= 1) return false
        val top = stack.removeAt(stack.size - 1)
        val prev = stack.last()
        val w = width.toFloat().coerceAtLeast(resources.displayMetrics.widthPixels.toFloat())
        top.animate().translationX(w).setDuration(220).withEndAction { removeView(top) }.start()
        prev.animate().translationX(0f).setDuration(220).start()
        return true
    }

    private fun push(v: View) {
        val prev = stack.lastOrNull()
        stack.add(v)
        addView(v, LayoutParams(-1, -1))
        val w = width.toFloat().coerceAtLeast(resources.displayMetrics.widthPixels.toFloat())
        v.translationX = w
        v.animate().translationX(0f).setDuration(260).setInterpolator(DecelerateInterpolator()).start()
        prev?.animate()?.translationX(-w * 0.25f)?.setDuration(260)?.start()
    }

    // ---- каркас страниц ----

    private fun page(bg: Int = BG, build: LinearLayout.() -> Unit): View {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, statusH + px(36f), 0, navH + px(48f))
            build()
        }
        return ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            setBackgroundColor(bg)
            addView(col, ViewGroup.LayoutParams(-1, -2))
        }
    }

    private fun label(text: String, sizeU: Float, color: Int, bold: Boolean = false): TextView =
        TextView(context).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_PX, sizeU * u)
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun card(rows: List<View>, tall: Boolean = false): LinearLayout {
        val c = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(CARD)
                cornerRadius = px(36f).toFloat()
            }
            clipToOutline = true
        }
        rows.forEachIndexed { i, r ->
            if (i > 0) {
                val d = View(context).apply { setBackgroundColor(DIV) }
                c.addView(d, lp(-1, maxOf(1, (u * 1.5f).toInt())).apply { leftMargin = px(120f) })
            }
            c.addView(r, lp(-1, if (tall) -2 else px(117f)))
        }
        return c
    }

    private fun pressable(v: View) {
        val ta = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        v.background = ta.getDrawable(0)
        ta.recycle()
        v.isClickable = true
    }

    // ---- строки ----

    /** Строка главного меню: цветной значок, название, стрелка. */
    private fun mainRow(kind: Int, title: String, onClick: () -> Unit): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(18f), 0, px(28f), 0)
        }
        pressable(row)
        row.addView(BadgeIconView(context, kind), lp(px(84f), px(84f)))
        row.addView(label(title, 40f, TEXT), lp(0, -2, 1f).apply { leftMargin = px(20f) })
        row.addView(ChevronView(context), lp(px(30f), px(40f)))
        row.setOnClickListener { onClick() }
        return row
    }

    private fun lp(w: Int, h: Int, weight: Float) = LinearLayout.LayoutParams(w, h, weight)

    private fun actionRow(title: String, onClick: () -> Unit): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(32f), 0, px(28f), 0)
        }
        pressable(row)
        row.addView(label(title, 38f, TEXT), lp(0, -2, 1f))
        row.addView(ChevronView(context), lp(px(30f), px(40f)))
        row.setOnClickListener { onClick() }
        return row
    }

    private fun infoRow(title: String, value: String): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(32f), 0, px(32f), 0)
        }
        row.addView(label(title, 38f, TEXT), lp(0, -2, 1f))
        row.addView(label(value, 34f, GRAY).apply { gravity = Gravity.END }, lp(0, -2, 1f))
        return row
    }

    private fun switchRow(title: String, key: String, def: Boolean): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(32f), 0, px(28f), 0)
        }
        pressable(row)
        val sw = Switch(context).apply {
            isChecked = Prefs.get(context, key, def)
            setOnCheckedChangeListener { _, v ->
                Prefs.set(context, key, v)
                host.onSettingChanged()
            }
        }
        row.addView(label(title, 38f, TEXT), lp(0, -2, 1f))
        row.addView(sw, lp(-2, -2))
        row.setOnClickListener { sw.toggle() }
        return row
    }

    private fun LinearLayout.note(text: String) {
        addView(
            label(text, 30f, GRAY),
            lp(-1, -2).apply { setMargins(px(64f), 0, px(64f), px(30f)) }
        )
    }

    /** Подстраница: стрелка назад + заголовок. */
    private fun subPage(title: String, build: LinearLayout.() -> Unit): View = page {
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(28f), 0, px(28f), 0)
        }
        val back = ChevronView(context, left = true, colorInt = TEXT)
        back.setOnClickListener { handleBack() }
        head.addView(back, lp(px(44f), px(64f)))
        head.addView(label(title, 62f, TEXT, bold = true), lp(-2, -2).apply { leftMargin = px(14f) })
        addView(head, lp(-1, -2).apply { bottomMargin = px(30f) })
        build()
    }

    // ---- страницы ----

    private fun desktopPage(): View = subPage("Рабочий стол") {
        addView(card(listOf(
            actionRow("Обои лаунчера") { host.pickWallpaper() },
            actionRow("Сбросить расположение иконок") {
                AlertDialog.Builder(context)
                    .setTitle("Сбросить расположение?")
                    .setMessage("Иконки и папки вернутся на свои места по умолчанию.")
                    .setPositiveButton("Сбросить") { _, _ -> host.resetLayout() }
                    .setNegativeButton("Отмена", null)
                    .show()
            },
            actionRow("Лаунчер по умолчанию") { host.openHomeSettings() }
        )), cardLp())
        note("Обои лаунчера нужны, чтобы фон папок и дока был размытым.")
    }

    private fun dockPage(): View = subPage("Док панель") {
        addView(card(listOf(switchRow("Фон дока", Prefs.DOCK_PLATE, true))), cardLp())
        note("Размытая плашка под иконками дока. Иконки можно переносить в док долгим нажатием.")
    }

    private fun langPage(): View = subPage("Язык") {
        addView(card(listOf(actionRow("Язык системы") { host.openLocale() })), cardLp())
        note("Лаунчер использует язык, выбранный в системе.")
    }

    /** Строка с ползунком 0..100: название, пояснение, значение справа. */
    private fun sliderRow(
        title: String,
        sub: String,
        key: String,
        def: Int,
        fmt: (Int) -> String,
        seeks: MutableList<Triple<SeekBar, String, Int>>,
        onChange: () -> Unit = {}
    ): View {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(32f), px(26f), px(32f), px(22f))
        }
        val value = label(fmt(Prefs.getInt(context, key, def)), 34f, GRAY)
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(label(title, 38f, TEXT), lp(0, -2, 1f))
        head.addView(value, lp(-2, -2))
        col.addView(head, lp(-1, -2))
        col.addView(label(sub, 28f, GRAY), lp(-1, -2).apply { topMargin = px(4f) })

        val sb = SeekBar(context).apply {
            max = 100
            progress = Prefs.getInt(context, key, def)
            progressTintList = ColorStateList.valueOf(ACCENT)
            thumbTintList = ColorStateList.valueOf(ACCENT)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    value.text = fmt(p)
                    Prefs.setInt(context, key, p)
                    host.onSettingChanged()
                    onChange()
                }

                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }
        col.addView(sb, lp(-1, -2).apply { topMargin = px(14f) })
        seeks.add(Triple(sb, key, def))
        return col
    }

    private fun animPage(): View = subPage("Анимации") {
        val seeks = ArrayList<Triple<SeekBar, String, Int>>()

        // живой предпросмотр: перезапускается при любом изменении ползунков
        val preview = AnimPreviewView(context)
        val changed = { preview.refresh() }
        addView(card(listOf(preview), tall = true), cardLp())

        addView(card(listOf(switchRow("Анимация запуска и закрытия приложений", Prefs.ANIM, true))), cardLp())
        addView(card(listOf(
            sliderRow(
                "Пауза перед запуском", "Анимация проигрывается сразу, а само приложение откроется с задержкой",
                Prefs.ANIM_PAUSE, 0, { "${it * 10} мс" }, seeks, changed
            ),
            sliderRow(
                "Тяжесть анимации", "Инерция: медленный разгон и мягкое затухание. Размер карточки не меняется",
                Prefs.ANIM_HEAVY, 0, { "$it%" }, seeks, changed
            ),
            sliderRow(
                "Зум", "100% — карточка вырастает из иконки, 0% — без зума: плавно появляется сразу на весь экран",
                Prefs.ANIM_ZOOM, 100, { "$it%" }, seeks, changed
            ),
            sliderRow(
                "Скорость анимации", "Быстрее или медленнее",
                Prefs.ANIM_SPEED, 50,
                { String.format(java.util.Locale.US, "×%.1f", Math.pow(2.0, (it - 50) / 50.0)) }, seeks, changed
            ),
            sliderRow(
                "Скругление углов", "Радиус углов карточки, сохраняется и на весь экран",
                Prefs.ANIM_RADIUS, 50, { "$it%" }, seeks, changed
            ),
            sliderRow(
                "Ширина карточки", "Какую часть пути карточка уже прошла по ширине в момент появления",
                Prefs.ANIM_W, 56, { "$it%" }, seeks, changed
            ),
            sliderRow(
                "Высота карточки", "Какую часть пути карточка уже прошла по высоте в момент появления",
                Prefs.ANIM_H, 31, { "$it%" }, seeks, changed
            )
        ), tall = true), cardLp())
        addView(card(listOf(actionRow("Сбросить настройки анимаций") {
            seeks.forEach { (sb, _, def) -> sb.progress = def }
        })), cardLp())
        note("Иконка вырастает в карточку на весь экран и сжимается обратно при закрытии.")
    }

    /** Блок «красная метка + подпись + значение». */
    private fun infoBlock(title: String, value: String, arrow: Boolean = false): LinearLayout {
        val b = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(View(context).apply { setBackgroundColor(RED) }, lp(maxOf(2, px(3f)), px(24f)))
        top.addView(label(title, 30f, LABEL_GRAY), lp(-2, -2).apply { leftMargin = px(14f) })
        if (arrow) top.addView(label("›", 34f, LABEL_GRAY), lp(-2, -2).apply { leftMargin = px(8f) })
        b.addView(top, lp(-2, -2))
        b.addView(label(value, 38f, Color.parseColor("#1B1B1F")), lp(-2, -2).apply {
            topMargin = px(8f)
            leftMargin = px(17f)
        })
        return b
    }

    private fun LinearLayout.infoRow1(block: View) {
        addView(block, lp(-1, -2).apply { setMargins(px(47f), 0, px(47f), px(54f)) })
    }

    private fun LinearLayout.infoRow2(left: View, right: View) {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(left, lp(0, -2, 1f))
        row.addView(right, lp(0, -2, 1f))
        addView(row, lp(-1, -2).apply { setMargins(px(47f), 0, px(47f), px(54f)) })
    }

    /** «О телефоне»: баннер nextOS, название устройства и характеристики телефона пользователя. */
    private fun aboutPage(): View = page(ABOUT_BG) {
        // шапка
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(28f), 0, px(28f), 0)
        }
        val back = ChevronView(context, left = true, colorInt = TEXT)
        back.setOnClickListener { handleBack() }
        head.addView(back, lp(px(44f), px(64f)))
        head.addView(label("О телефоне", 40f, Color.parseColor("#26262B")), lp(-2, -2).apply { leftMargin = px(14f) })
        addView(head, lp(-1, -2).apply { bottomMargin = px(34f) })

        // баннер с версией
        val bannerW = 768f - 94f
        addView(
            BannerView(context, NextOS.VERSION),
            lp(-1, px(bannerW * 0.66f)).apply { setMargins(px(47f), 0, px(47f), px(44f)) }
        )

        // название устройства
        addView(
            label(DeviceInfo.deviceName(context), 72f, Color.parseColor("#1B1B1F")).apply {
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            },
            lp(-1, -2).apply { setMargins(px(47f), 0, px(47f), px(40f)) }
        )
        addView(
            View(context).apply { setBackgroundColor(Color.parseColor("#DDDDE6")) },
            lp(-1, maxOf(1, (u * 1.5f).toInt())).apply { setMargins(px(47f), 0, px(47f), px(46f)) }
        )

        infoRow1(infoBlock("Название устройства", DeviceInfo.deviceName(context), arrow = true))
        infoRow1(infoBlock("Процессор", DeviceInfo.processor()))
        infoRow2(
            infoBlock("Память телефона", DeviceInfo.storageTotal()),
            infoBlock("ОЗУ", DeviceInfo.ram(context))
        )
        infoRow2(
            infoBlock("Свободно в памяти", DeviceInfo.storageFree()),
            infoBlock("Экран", DeviceInfo.screen(context))
        )
        infoRow2(
            infoBlock("Ёмкость батареи", DeviceInfo.battery(context)),
            infoBlock("Версия Android", DeviceInfo.android())
        )
        infoRow1(infoBlock("Версия nextOS", NextOS.VERSION))
    }

    private fun entries(): List<Entry> = listOf(
        Entry("Рабочий стол", 0) { desktopPage() },
        Entry("Обои лаунчера", 0) { desktopPage() },
        Entry("Сбросить расположение иконок", 0) { desktopPage() },
        Entry("Док панель", 1) { dockPage() },
        Entry("Фон дока", 1) { dockPage() },
        Entry("Язык", 2) { langPage() },
        Entry("Язык системы", 2) { langPage() },
        Entry("Анимации", 3) { animPage() },
        Entry("Анимация запуска приложений", 3) { animPage() },
        Entry("О телефоне", 4) { aboutPage() },
        Entry("Процессор", 4) { aboutPage() },
        Entry("Память телефона", 4) { aboutPage() },
        Entry("Версия nextOS", 4) { aboutPage() }
    )

    private fun mainPage(): View = page {
        addView(
            label("Настройки", 76f, TEXT, bold = true),
            lp(-1, -2).apply { setMargins(px(48f), 0, px(48f), px(26f)) }
        )

        // поиск
        val edit = EditText(context).apply {
            hint = "Поиск в настройках"
            setHintTextColor(GRAY)
            setTextColor(TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 38f * u)
            background = null
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT
            setPadding(0, 0, 0, 0)
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(30f), 0, px(30f), 0)
            background = GradientDrawable().apply {
                setColor(PILL)
                cornerRadius = px(60f).toFloat()
            }
        }
        box.addView(SearchIconView(context), lp(px(40f), px(40f)))
        box.addView(edit, lp(0, -1, 1f).apply { leftMargin = px(18f) })
        addView(box, lp(-1, px(85f)).apply { setMargins(px(44f), 0, px(44f), px(36f)) })

        // основные группы
        val groups = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        groups.addView(card(listOf(
            mainRow(0, "Рабочий стол") { push(desktopPage()) },
            mainRow(1, "Док панель") { push(dockPage()) }
        )), cardLp())
        groups.addView(card(listOf(
            mainRow(2, "Язык") { push(langPage()) },
            mainRow(3, "Анимации") { push(animPage()) }
        )), cardLp())
        groups.addView(card(listOf(
            mainRow(4, "О телефоне") { push(aboutPage()) }
        )), cardLp())
        addView(groups, lp(-1, -2))

        // результаты поиска
        val results = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        addView(results, lp(-1, -2))

        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim().orEmpty()
                results.removeAllViews()
                if (q.isEmpty()) {
                    groups.visibility = View.VISIBLE
                    results.visibility = View.GONE
                    return
                }
                groups.visibility = View.GONE
                results.visibility = View.VISIBLE
                val hits = entries().filter { it.title.contains(q, ignoreCase = true) }
                if (hits.isEmpty()) {
                    results.addView(
                        label("Ничего не найдено", 36f, GRAY),
                        lp(-1, -2).apply { setMargins(px(64f), px(20f), px(64f), 0) }
                    )
                } else {
                    results.addView(card(hits.map { e -> mainRow(e.kind, e.title) { push(e.page()) } }), cardLp())
                }
            }
        })
    }
}

/** Цветной круглый значок с белым рисунком. */
private class BadgeIconView(ctx: Context, private val kind: Int) : View(ctx) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tintStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()
    private val path = Path()

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) } // нужно для мягкой тени на старых Android

    private fun rr(l: Float, t: Float, r: Float, b: Float, rad: Float, p: Paint, c: Canvas) {
        rect.set(l, t, r, b)
        c.drawRoundRect(rect, rad, rad, p)
    }

    private fun star(c: Canvas, x: Float, y: Float, r: Float) {
        path.reset()
        path.moveTo(x, y - r)
        path.quadTo(x, y, x + r, y)
        path.quadTo(x, y, x, y + r)
        path.quadTo(x, y, x - r, y)
        path.quadTo(x, y, x, y - r)
        path.close()
        c.drawPath(path, white)
    }

    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        val k = s * 0.42f // радиус круга
        val (c1, c2) = COLORS[kind]
        fill.shader = LinearGradient(cx - k, cy - k, cx + k, cy + k, c1, c2, Shader.TileMode.CLAMP)
        fill.setShadowLayer(s * 0.12f, 0f, s * 0.06f, (c2 and 0x00FFFFFF) or 0x66000000)
        c.drawCircle(cx, cy, k, fill)
        fill.clearShadowLayer()

        when (kind) {
            0 -> { // рабочий стол: 4 плитки
                val t = 0.52f * k
                val g = 0.1f * k
                val x0 = cx - t - g / 2f
                val y0 = cy - t - g / 2f
                white.alpha = 255
                rr(x0, y0, x0 + t, y0 + t, 0.14f * k, white, c)
                white.alpha = 200
                rr(x0 + t + g, y0, x0 + 2 * t + g, y0 + t, 0.14f * k, white, c)
                rr(x0, y0 + t + g, x0 + t, y0 + 2 * t + g, 0.14f * k, white, c)
                tint.color = Color.parseColor("#FF9A5C")
                rr(x0 + t + g, y0 + t + g, x0 + 2 * t + g, y0 + 2 * t + g, 0.14f * k, tint, c)
                white.alpha = 255
            }
            1 -> { // док: плашка с тремя точками
                white.alpha = 235
                rr(cx - 0.72f * k, cy - 0.3f * k, cx + 0.72f * k, cy + 0.3f * k, 0.3f * k, white, c)
                white.alpha = 255
                tint.color = Color.parseColor("#1FA588")
                for (dx in floatArrayOf(-0.36f, 0f, 0.36f)) c.drawCircle(cx + dx * k, cy, 0.11f * k, tint)
            }
            2 -> { // язык: глобус и плитка с буквой A
                val gx = cx - 0.08f * k
                val gy = cy - 0.08f * k
                stroke.strokeWidth = 0.09f * k
                c.drawCircle(gx, gy, 0.55f * k, stroke)
                rect.set(gx - 0.24f * k, gy - 0.55f * k, gx + 0.24f * k, gy + 0.55f * k)
                c.drawOval(rect, stroke)
                c.drawLine(gx - 0.55f * k, gy, gx + 0.55f * k, gy, stroke)
                rr(cx + 0.22f * k, cy + 0.2f * k, cx + 0.78f * k, cy + 0.78f * k, 0.14f * k, white, c)
                text.color = Color.parseColor("#4A4FD8")
                text.textSize = 0.5f * k
                c.drawText("A", cx + 0.5f * k, cy + 0.49f * k - (text.ascent() + text.descent()) / 2f, text)
            }
            3 -> { // анимации: волшебная палочка и искры
                stroke.strokeWidth = 0.17f * k
                c.drawLine(cx - 0.5f * k, cy + 0.5f * k, cx + 0.28f * k, cy - 0.28f * k, stroke)
                star(c, cx + 0.42f * k, cy - 0.46f * k, 0.26f * k)
                star(c, cx + 0.58f * k, cy + 0.05f * k, 0.14f * k)
                star(c, cx - 0.05f * k, cy - 0.6f * k, 0.14f * k)
            }
            else -> { // о телефоне: телефон с буквой i
                rr(cx - 0.32f * k, cy - 0.58f * k, cx + 0.32f * k, cy + 0.58f * k, 0.14f * k, white, c)
                tint.color = Color.parseColor("#2FA4C9")
                c.drawCircle(cx, cy - 0.25f * k, 0.07f * k, tint)
                tintStroke.color = Color.parseColor("#2FA4C9")
                tintStroke.strokeWidth = 0.12f * k
                c.drawLine(cx, cy - 0.08f * k, cx, cy + 0.3f * k, tintStroke)
            }
        }
    }

    private companion object {
        val COLORS = arrayOf(
            Color.parseColor("#4FC3F7") to Color.parseColor("#1E88E5"),
            Color.parseColor("#4DD0A7") to Color.parseColor("#1FA588"),
            Color.parseColor("#7C6CF2") to Color.parseColor("#4A4FD8"),
            Color.parseColor("#FFA64D") to Color.parseColor("#FF5E8A"),
            Color.parseColor("#5DD6C8") to Color.parseColor("#2FA4C9")
        )
    }
}

/** Стрелка › (или ‹ при left = true). */
private class ChevronView(
    ctx: Context,
    private val left: Boolean = false,
    colorInt: Int = Color.parseColor("#B4B6C0")
) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = colorInt
    }
    private val path = Path()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.strokeWidth = w * 0.14f
        path.reset()
        if (!left) {
            path.moveTo(w * 0.3f, h * 0.2f)
            path.lineTo(w * 0.7f, h * 0.5f)
            path.lineTo(w * 0.3f, h * 0.8f)
        } else {
            path.moveTo(w * 0.7f, h * 0.2f)
            path.lineTo(w * 0.3f, h * 0.5f)
            path.lineTo(w * 0.7f, h * 0.8f)
        }
        c.drawPath(path, p)
    }
}

/** Лупа в строке поиска. */
private class SearchIconView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#8E8E93")
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        p.strokeWidth = w * 0.09f
        c.drawCircle(w * 0.42f, w * 0.42f, w * 0.3f, p)
        c.drawLine(w * 0.64f, w * 0.64f, w * 0.88f, w * 0.88f, p)
    }
}

/** Баннер «nextOS 1.0.0» с градиентом оранжевый → розовый. */
private class BannerView(ctx: Context, private val version: String) : View(ctx) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
    }
    private val red = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#E5383B")
    }
    private val tNext = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    private val tOs = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }
    private val tVer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    private val clip = Path()
    private val rect = RectF()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        clip.reset()
        rect.set(0f, 0f, w, h)
        clip.addRoundRect(rect, w * 0.07f, w * 0.07f, Path.Direction.CW)
        c.clipPath(clip)

        // основа: оранжевый → персиковый
        fill.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(Color.parseColor("#E0701C"), Color.parseColor("#F0933A"), Color.parseColor("#F8C98E")),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRect(rect, fill)
        // розовое свечение в левом нижнем углу
        fill.shader = RadialGradient(
            0f, h, w * 0.8f,
            Color.parseColor("#E6C2306F"), Color.parseColor("#00C2306F"), Shader.TileMode.CLAMP
        )
        c.drawRect(rect, fill)
        // светлое пятно справа
        fill.shader = RadialGradient(
            w * 0.92f, h * 0.55f, w * 0.5f,
            Color.parseColor("#CCFFF1D6"), Color.parseColor("#00FFF1D6"), Shader.TileMode.CLAMP
        )
        c.drawRect(rect, fill)
        fill.shader = null
        // тонкие дуги
        arc.strokeWidth = w * 0.012f
        arc.alpha = 90
        c.drawCircle(w * 1.05f, h * 0.45f, w * 0.52f, arc)
        arc.alpha = 55
        c.drawCircle(w * 1.05f, h * 0.45f, w * 0.58f, arc)

        // логотип: next (жирный) + OS (тонкий) + версия (жирная)
        var sNext = w * 0.157f
        var sSmall = w * 0.107f
        tNext.textSize = sNext
        tOs.textSize = sSmall
        tVer.textSize = sSmall
        val gap = w * 0.03f
        var total = tNext.measureText("next") + gap * 0.4f + tOs.measureText("OS") + gap + tVer.measureText(version)
        if (total > w * 0.86f) { // не вылезаем за края
            val k = w * 0.86f / total
            sNext *= k
            sSmall *= k
            tNext.textSize = sNext
            tOs.textSize = sSmall
            tVer.textSize = sSmall
            total *= k
        }
        val base = h * 0.54f
        var x = (w - total) / 2f
        c.drawText("next", x, base, tNext)
        // красная дуга под «x»
        val wNe = tNext.measureText("ne")
        val wX = tNext.measureText("x")
        red.strokeWidth = w * 0.014f
        rect.set(x + wNe + wX / 2f - w * 0.05f, base - w * 0.02f, x + wNe + wX / 2f + w * 0.05f, base + w * 0.07f)
        c.drawArc(rect, 20f, 140f, false, red)
        x += tNext.measureText("next") + gap * 0.4f
        c.drawText("OS", x, base, tOs)
        x += tOs.measureText("OS") + gap
        c.drawText(version, x, base, tVer)
    }
}
