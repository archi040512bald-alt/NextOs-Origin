package com.example.pixellauncher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.animation.PathInterpolator

/**
 * Анимация запуска/закрытия приложения (как на референсе):
 * иконка вырастает в белую карточку с логотипом по центру, карточка раскрывается на весь экран.
 * При закрытии — наоборот, карточка сжимается обратно в иконку.
 */
class LaunchAnimView(ctx: Context) : View(ctx) {

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val from = RectF()
    private val rect = RectF()
    private val dst = RectF()
    private val src = Rect()
    private var icon: Bitmap? = null
    private var p = 0f   // 0 — иконка, 1 — весь экран
    private var anim: ValueAnimator? = null

    init {
        visibility = GONE
        isClickable = true // пока идёт анимация, касания не проходят к рабочему столу
    }

    val isShown2: Boolean get() = visibility == VISIBLE
    val running: Boolean get() = anim?.isRunning == true

    private fun run(fromP: Float, toP: Float, dur: Long, onEnd: () -> Unit) {
        anim?.cancel()
        visibility = VISIBLE
        p = fromP
        invalidate()
        anim = ValueAnimator.ofFloat(fromP, toP).apply {
            duration = dur
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener {
                p = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(a: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(a: Animator) {
                    if (!cancelled) onEnd()
                }
            })
            start()
        }
    }

    /** Запуск: из прямоугольника иконки (координаты экрана) на весь экран. */
    fun open(fromRect: RectF, bmp: Bitmap, onFull: () -> Unit) {
        from.set(fromRect)
        icon = bmp
        run(0f, 1f, 380, onFull)
    }

    /** Закрытие: с полного экрана обратно в прямоугольник иконки. */
    fun close(toRect: RectF, bmp: Bitmap?) {
        from.set(toRect)
        icon = bmp
        run(1f, 0f, 320) { hide() }
    }

    fun hide() {
        anim?.cancel()
        visibility = GONE
        p = 0f
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val e = p
        rect.set(
            lerp(from.left, 0f, e), lerp(from.top, 0f, e),
            lerp(from.right, w, e), lerp(from.bottom, h, e)
        )

        // радиус: от скругления иконки к скруглению экрана, в самом конце — 0 (окно приложения)
        val iconR = from.width() * 0.30f
        val screenR = w * 0.07f
        val squareK = 1f - ((e - 0.9f) / 0.1f).coerceIn(0f, 1f)
        val radius = lerp(iconR, screenR, e) * squareK

        // белая карточка проявляется быстро, пока иконка закрывает её целиком
        cardPaint.alpha = (255 * (e / 0.35f).coerceIn(0f, 1f)).toInt()
        c.drawRoundRect(rect, radius, radius, cardPaint)

        // логотип по центру карточки: от размера иконки до ~18% ширины экрана
        val bmp = icon ?: return
        val size = lerp(from.width(), w * 0.18f, e)
        src.set(0, 0, bmp.width, bmp.height)
        dst.set(
            rect.centerX() - size / 2f, rect.centerY() - size / 2f,
            rect.centerX() + size / 2f, rect.centerY() + size / 2f
        )
        c.drawBitmap(bmp, src, dst, iconPaint)
    }
}
