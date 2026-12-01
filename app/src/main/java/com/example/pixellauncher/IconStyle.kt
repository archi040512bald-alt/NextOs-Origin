package com.example.pixellauncher

import android.content.Context

/** Стиль иконок рабочего стола («Куб настройки»): скругление, размер, цветные/монохромные. */
object IconStyle {
    @Volatile var size = 0.655f   // размер иконки как доля ширины ячейки
    @Volatile var radius = 0.30f  // скругление как доля стороны иконки
    @Volatile var mono = false
    @Volatile var noBg = false    // убрать белую подложку (светлый фон иконки)

    fun radiusOf(v: Int) = 0.18f + 0.32f * v / 100f
    fun sizeOf(v: Int) = 0.42f + 0.45f * v / 100f // 0 → 0.42, 52 → 0.65 (как раньше), 100 → 0.87

    fun styleLabel(v: Int) = when {
        v < 34 -> "Квадратные"
        v < 67 -> "Скруглённые"
        else -> "Круглые"
    }

    fun sizeLabel(v: Int) = when {
        v < 34 -> "Маленькие"
        v < 67 -> "Средние"
        else -> "Большие"
    }

    fun load(ctx: Context) {
        radius = radiusOf(Prefs.getInt(ctx, Prefs.ICON_STYLE, 38))
        size = sizeOf(Prefs.getInt(ctx, Prefs.ICON_SIZE, 52))
        mono = Prefs.get(ctx, Prefs.ICON_MONO, false)
        noBg = Prefs.get(ctx, Prefs.ICON_NOBG, false)
    }
}
