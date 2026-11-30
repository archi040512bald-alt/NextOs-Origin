package com.example.pixellauncher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable

/** Приводит все иконки к единой форме (скруглённый квадрат) и кэширует в Bitmap. */
object IconShaper {
    const val SIZE = 192

    fun shape(d: Drawable): Bitmap {
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = SIZE.toFloat()
        val path = Path().apply {
            addRoundRect(RectF(0f, 0f, s, s), s * IconStyle.radius, s * IconStyle.radius, Path.Direction.CW)
        }
        c.clipPath(path)
        if (d is AdaptiveIconDrawable) {
            // слои 108dp, видимая часть 72dp
            var layer = (SIZE * 108f / 72f).toInt()
            val bg = d.background
            // «без подложки»: светлый (почти белый) фон не рисуем, а логотип чуть увеличиваем
            val skipBg = IconStyle.noBg && isLight(bg)
            if (skipBg) layer = (layer * 1.22f).toInt()
            val off = -(layer - SIZE) / 2
            if (!skipBg) bg?.let { it.setBounds(off, off, off + layer, off + layer); it.draw(c) }
            d.foreground?.let { it.setBounds(off, off, off + layer, off + layer); it.draw(c) }
        } else {
            if (!IconStyle.noBg) c.drawColor(Color.WHITE)
            val inset = (SIZE * 0.14f).toInt()
            d.setBounds(inset, inset, SIZE - inset, SIZE - inset)
            d.draw(c)
        }
        return if (IconStyle.mono) gray(bmp) else bmp
    }

    /** Светлый ли фон: считаем средний цвет непрозрачных пикселей на маленьком рисунке. */
    private fun isLight(bg: Drawable?): Boolean {
        if (bg == null) return false
        val n = 8
        val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        bg.setBounds(0, 0, n, n)
        bg.draw(Canvas(b))
        var r = 0L
        var g = 0L
        var bl = 0L
        var cnt = 0
        for (x in 0 until n) for (y in 0 until n) {
            val px = b.getPixel(x, y)
            if (Color.alpha(px) > 200) {
                r += Color.red(px)
                g += Color.green(px)
                bl += Color.blue(px)
                cnt++
            }
        }
        b.recycle()
        if (cnt < n * n / 2) return false
        val ar = r / cnt
        val ag = g / cnt
        val ab = bl / cnt
        return ar >= 225 && ag >= 225 && ab >= 225 && maxOf(ar, ag, ab) - minOf(ar, ag, ab) <= 20
    }

    /** Монохромный вариант иконки (стиль «Монохром» в кубе настроек). */
    private fun gray(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        Canvas(out).drawBitmap(src, 0f, 0f, paint)
        return out
    }
}
