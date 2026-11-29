package com.example.pixellauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import android.view.animation.PathInterpolator
import kotlin.math.exp
import kotlin.math.pow

/**
 * Анимация запуска и закрытия приложения, снятая с референсного видео (покадровые замеры).
 *
 * ЗАПУСК (~300 мс):
 *  0–50 мс   иконка слегка «вспухает» (до 1.12)
 *  с 50 мс   появляется белая карточка уже крупной (≈56% пути по ширине, ≈31% по высоте),
 *            ширина раскрывается быстрее высоты, карточка растёт от иконки на весь экран.
 *            Внутри — логотип по центру (≈36% ширины карточки).
 * ЗАКРЫТИЕ (~280 мс + 120 мс):
 *  карточка сжимается к иконке (высота сжимается быстрее ширины), логотип перетекает
 *  в иконку, после чего иконка «пружинит» (1.15 → 1.0).
 *
 * Время считается по часам, а не через ValueAnimator, поэтому анимация не зависит от
 * системной настройки «Масштаб анимации».
 */
class LaunchAnimView(ctx: Context) : View(ctx) {

    private enum class Mode { NONE, OPEN, CLOSE }

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val from = RectF()
    private val rect = RectF()
    private val dst = RectF()
    private val src = Rect()
    private var icon: Bitmap? = null

    private var mode = Mode.NONE
    private var startTime = 0L
    private var onEnd: (() -> Unit)? = null

    // состояние кадра
    private var ew = 0f            // прогресс по ширине: 0 — иконка, 1 — экран
    private var eh = 0f            // прогресс по высоте (отстаёт от ширины)
    private var cardVisible = false
    private var iconScale = 1f

    // с чего начинается закрытие: 1/-1 — с полного экрана, иначе — с текущего состояния карточки (отмена запуска)
    private var closeW = 1f
    private var closeH = -1f

    private val closeEase = PathInterpolator(0.3f, 0f, 0.2f, 1f)

    init {
        visibility = GONE
        isClickable = true // пока идёт анимация, касания не проходят к рабочему столу
    }

    val isShown2: Boolean get() = visibility == VISIBLE
    val running: Boolean get() = mode != Mode.NONE

    /** Идёт анимация запуска (приложение ещё не стартовало). */
    val opening: Boolean get() = mode == Mode.OPEN

    private val tick = object : Runnable {
        override fun run() {
            if (mode == Mode.NONE) return
            val t = (SystemClock.uptimeMillis() - startTime).toFloat()
            val total = if (mode == Mode.OPEN) OPEN_MS else CLOSE_MS + SETTLE_MS
            update(t)
            invalidate()
            if (t >= total) finish() else postOnAnimation(this)
        }
    }

    private fun begin(m: Mode, end: () -> Unit) {
        removeCallbacks(tick)
        mode = m
        onEnd = end
        visibility = VISIBLE
        startTime = SystemClock.uptimeMillis()
        update(0f)
        invalidate()
        postOnAnimation(tick)
    }

    private fun finish() {
        val cb = onEnd
        onEnd = null
        mode = Mode.NONE
        cb?.invoke()
    }

    /** Запуск: из прямоугольника иконки (координаты экрана) на весь экран. */
    fun open(fromRect: RectF, bmp: Bitmap, onFull: () -> Unit) {
        from.set(fromRect)
        icon = bmp
        begin(Mode.OPEN, onFull)
    }

    /** Закрытие: с полного экрана обратно в прямоугольник иконки. */
    fun close(toRect: RectF, bmp: Bitmap?) {
        from.set(toRect)
        icon = bmp
        closeW = 1f
        closeH = -1f
        begin(Mode.CLOSE) { hide() }
    }

    /**
     * Отмена запуска (Home, «назад» или жест во время анимации): приложение НЕ стартует,
     * карточка возвращается в иконку с того места, где была.
     */
    fun cancelOpen() {
        if (mode != Mode.OPEN) return
        if (!cardVisible) { // карточки ещё нет, только «вспухшая» иконка
            hide()
            return
        }
        closeW = ew
        closeH = eh
        begin(Mode.CLOSE) { hide() } // begin обнуляет отложенный запуск приложения
    }

    fun hide() {
        removeCallbacks(tick)
        mode = Mode.NONE
        onEnd = null
        visibility = GONE
        cardVisible = false
        ew = 0f
        eh = 0f
        iconScale = 1f
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Состояние анимации на момент t (мс от начала). */
    private fun update(t: Float) {
        when (mode) {
            Mode.OPEN -> {
                if (t < POP_MS) {
                    cardVisible = false
                    iconScale = 1f + 0.12f * (t / POP_MS)
                    ew = 0f
                    eh = 0f
                } else {
                    cardVisible = true
                    iconScale = 1f
                    val a = t - POP_MS
                    var w = 1f - (1f - 0.56f) * exp(-a / 45f)
                    var h = 1f - (1f - 0.31f) * exp(-a / 70f)
                    if (a > 200f) { // дотягиваем до 1 в конце
                        val k = ((a - 200f) / 50f).coerceIn(0f, 1f)
                        w = lerp(w, 1f, k)
                        h = lerp(h, 1f, k)
                    }
                    ew = w
                    eh = h
                }
            }
            Mode.CLOSE -> {
                cardVisible = true
                val v = (t / CLOSE_MS).coerceIn(0f, 1f)
                val k = 1f - closeEase.getInterpolation(v)
                ew = closeW * k
                eh = if (closeH < 0f) ew.pow(1.35f) else closeH * k
                iconScale = if (t <= CLOSE_MS) 1f
                else {
                    val s = ((t - CLOSE_MS) / SETTLE_MS).coerceIn(0f, 1f)
                    1f + 0.15f * (1f - s) * (1f - s)
                }
            }
            Mode.NONE -> Unit
        }
    }

    override fun onDraw(c: Canvas) {
        if (mode == Mode.NONE && !cardVisible) return
        val bmp = icon
        val w = width.toFloat()
        val h = height.toFloat()

        // фаза «вспухания» иконки перед появлением карточки
        if (!cardVisible) {
            if (bmp != null) {
                val s = from.width() * iconScale
                dst.set(
                    from.centerX() - s / 2f, from.centerY() - s / 2f,
                    from.centerX() + s / 2f, from.centerY() + s / 2f
                )
                src.set(0, 0, bmp.width, bmp.height)
                c.drawBitmap(bmp, src, dst, iconPaint)
            }
            return
        }

        // положение карточки: каждая сторона едет к краю экрана со своим прогрессом
        rect.set(
            lerp(from.left, 0f, ew), lerp(from.top, 0f, eh),
            lerp(from.right, w, ew), lerp(from.bottom, h, eh)
        )

        // скругление: у иконки ~30%, у карточки ~8.5% ширины экрана, у полного экрана — 0
        val iconR = from.width() * 0.30f
        val cardR = w * 0.085f
        val r0 = lerp(iconR, cardR, (ew * 2f).coerceAtMost(1f))
        val radius = r0 * (1f - smooth(0.92f, 1f, ew))
        c.drawRoundRect(rect, radius, radius, cardPaint)
        if (bmp == null) return
        src.set(0, 0, bmp.width, bmp.height)
        val cw = rect.width()

        // «призрак» иконки у верхнего края карточки (перетекание иконки в карточку и обратно)
        val ghostA = 1f - smooth(0.10f, 0.60f, ew)
        if (ghostA > 0f) {
            val gs: Float
            val gy: Float
            if (ew < 0.01f) {
                // карточка схлопнулась в иконку: «пружина» иконки вокруг её центра
                gs = cw * iconScale
                gy = rect.centerY()
            } else {
                gs = cw * (0.92f + 0.08f * (1f - ew).pow(3))
                gy = rect.top + gs / 2f + (cw - gs) / 2f
            }
            val gx = rect.centerX()
            dst.set(gx - gs / 2f, gy - gs / 2f, gx + gs / 2f, gy + gs / 2f)
            iconPaint.alpha = (255 * ghostA).toInt()
            c.drawBitmap(bmp, src, dst, iconPaint)
        }

        // логотип по центру: ~86% карточки у иконки → ~36% на весь экран
        val mainA = smooth(0.05f, 0.45f, ew)
        if (mainA > 0f) {
            val ls = cw * (0.36f + 0.5f * (1f - ew).pow(2))
            dst.set(
                rect.centerX() - ls / 2f, rect.centerY() - ls / 2f,
                rect.centerX() + ls / 2f, rect.centerY() + ls / 2f
            )
            iconPaint.alpha = (255 * mainA).toInt()
            c.drawBitmap(bmp, src, dst, iconPaint)
        }
        iconPaint.alpha = 255
    }

    private companion object {
        const val POP_MS = 50f
        const val OPEN_MS = 300f
        const val CLOSE_MS = 280f
        const val SETTLE_MS = 120f
    }
}
