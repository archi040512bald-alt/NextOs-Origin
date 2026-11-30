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
            val layer = (SIZE * 108f / 72f).toInt()
            val off = -(layer - SIZE) / 2
            d.background?.let { it.setBounds(off, off, off + layer, off + layer); it.draw(c) }
            d.foreground?.let { it.setBounds(off, off, off + layer, off + layer); it.draw(c) }
        } else {
            c.drawColor(Color.WHITE)
            val inset = (SIZE * 0.14f).toInt()
            d.setBounds(inset, inset, SIZE - inset, SIZE - inset)
            d.draw(c)
        }
        return if (IconStyle.mono) gray(bmp) else bmp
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
