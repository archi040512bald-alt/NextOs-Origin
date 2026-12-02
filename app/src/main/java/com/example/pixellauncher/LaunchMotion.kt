package com.example.pixellauncher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.animation.PathInterpolator
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow

/**
 * Движение карточки запуска/закрытия приложения (по покадровым замерам референса).
 * Используется и настоящей анимацией (LaunchAnimView), и живым предпросмотром в настройках.
 *
 *  speed   — множитель скорости
 *  heavy   — «тяжесть» 0…1: ТОЛЬКО инерция по времени (медленный разгон, мягкое затухание),
 *            размеры и форма карточки не меняются
 *  radiusK — множитель скругления карточки (1 = как на референсе)
 *  startW / startH — какая доля пути до экрана пройдена по ширине/высоте в момент появления карточки
 */
class LaunchMotion {
    var speed = 1f
    var heavy = 0f
    var radiusK = 1f
    var startW = 0.56f
    var startH = 0.31f
    var zoom = 1f          // зум 0..1: 1 — карточка вырастает из иконки, 0 — без зума (плавно появляется на весь экран)

    var ew = 0f            // прогресс по ширине: 0 — иконка, 1 — экран
        private set
    var eh = 0f            // прогресс по высоте
        private set
    var cardVisible = false
        private set
    var iconScale = 1f
        private set

    private var prog = 1f      // прогресс появления карточки 0..1 (для плавного появления при малом зуме)
    private val eff = RectF()

    private var closeW = 1f
    private var closeH = -1f
    private var closeEase = PathInterpolator(0.3f, 0f, 0.2f, 1f)

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val dst = RectF()
    private val src = Rect()

    // длительности в «виртуальных» мс (до учёта скорости); тяжесть лишь растягивает время
    fun popMs() = 50f * (1f + 0.8f * heavy)
    fun cardMs() = 250f * (1f + 0.6f * heavy)
    fun closeMs() = 280f * (1f + 0.6f * heavy)
    fun settleMs() = 120f * (1f + 0.5f * heavy)
    fun openTotal() = popMs() + cardMs()
    fun closeTotal() = closeMs() + settleMs()

    fun reset() {
        ew = 0f
        eh = 0f
        cardVisible = false
        iconScale = 1f
    }

    /** Подготовка закрытия: fromH < 0 — с полного экрана, иначе — с текущего состояния карточки. */
    fun startClose(fromW: Float, fromH: Float) {
        closeW = fromW
        closeH = fromH
        closeEase = PathInterpolator(0.3f + 0.35f * heavy, 0f, 0.2f, 1f)
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Запуск: состояние на момент t (виртуальные мс). */
    fun updateOpen(t: Float) {
        val pop = popMs()
        if (t < pop) {
            cardVisible = false
            iconScale = 1f + 0.12f * (t / pop).pow(1f + heavy)
            ew = 0f
            eh = 0f
            prog = 0f
            return
        }
        cardVisible = true
        iconScale = 1f
        val x = ((t - pop) / cardMs()).coerceIn(0f, 1f)
        prog = x
        // тяжесть искажает только время: карточка дольше «раскачивается», но проходит тот же путь
        val a = x.pow(1f + 1.4f * heavy) * BASE_CARD_MS
        var w = 1f - (1f - startW) * exp(-a / 45f)
        var hh = 1f - (1f - startH) * exp(-a / 70f)
        val k = ((a - 0.8f * BASE_CARD_MS) / (0.2f * BASE_CARD_MS)).coerceIn(0f, 1f)
        w = lerp(w, 1f, k)
        hh = lerp(hh, 1f, k)
        ew = w
        eh = hh
    }

    /** Закрытие: состояние на момент t (виртуальные мс). */
    fun updateClose(t: Float) {
        cardVisible = true
        val cm = closeMs()
        val v = (t / cm).coerceIn(0f, 1f)
        val k = 1f - closeEase.getInterpolation(v)
        prog = k
        ew = closeW * k
        eh = if (closeH < 0f) ew.pow(1.35f) else closeH * k
        iconScale = if (t <= cm) 1f
        else {
            val s = ((t - cm) / settleMs()).coerceIn(0f, 1f)
            1f + 0.15f * (1f - s) * (1f - s)
        }
    }

    /** Откуда растёт карточка: при зуме < 1 начало смещается от иконки к целому экрану. */
    private fun effFrom(from: RectF, w: Float, h: Float): RectF {
        if (zoom >= 0.999f) return from
        eff.set(
            lerp(0f, from.left, zoom), lerp(0f, from.top, zoom),
            lerp(w, from.right, zoom), lerp(h, from.bottom, zoom)
        )
        return eff
    }

    /** Где карточка находится сейчас (для проверки касаний). */
    fun currentRect(from: RectF, w: Float, h: Float, out: RectF) {
        if (!cardVisible) {
            val s = from.width() * iconScale
            out.set(from.centerX() - s / 2f, from.centerY() - s / 2f, from.centerX() + s / 2f, from.centerY() + s / 2f)
        } else {
            val f = effFrom(from, w, h)
            out.set(
                lerp(f.left, 0f, ew), lerp(f.top, 0f, eh),
                lerp(f.right, w, ew), lerp(f.bottom, h, eh)
            )
        }
    }

    /**
     * Рисует карточку в области w × h (координаты canvas = координаты «экрана»).
     * from — прямоугольник иконки в тех же координатах.
     */
    fun draw(c: Canvas, from: RectF, w: Float, h: Float, bmp: Bitmap?) {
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

        // положение карточки: каждая сторона едет к краю со своим прогрессом
        val ef = effFrom(from, w, h)
        rect.set(
            lerp(ef.left, 0f, ew), lerp(ef.top, 0f, eh),
            lerp(ef.right, w, ew), lerp(ef.bottom, h, eh)
        )
        // при зуме < 1 карточка плавно проявляется, а не «выскакивает» на весь экран
        val aCard = zoom + (1f - zoom) * smooth(0f, 0.6f, prog)
        cardPaint.alpha = (255 * aCard).toInt()

        // скругление: у иконки ~30%, дальше — по настройке; углы сохраняются и на весь экран
        val iconR = ef.width() * IconStyle.radius
        val cardR = w * 0.085f * radiusK
        val r0 = lerp(iconR, cardR, (ew * 2f).coerceAtMost(1f))
        val radius = r0.coerceAtMost(min(rect.width(), rect.height()) / 2f)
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
                gs = cw * iconScale
                gy = rect.centerY()
            } else {
                gs = cw * (0.92f + 0.08f * (1f - ew).pow(3))
                gy = rect.top + gs / 2f + (cw - gs) / 2f
            }
            val gx = rect.centerX()
            dst.set(gx - gs / 2f, gy - gs / 2f, gx + gs / 2f, gy + gs / 2f)
            iconPaint.alpha = (255 * ghostA * aCard).toInt()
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
            iconPaint.alpha = (255 * mainA * aCard).toInt()
            c.drawBitmap(bmp, src, dst, iconPaint)
        }
        iconPaint.alpha = 255
    }

    private companion object {
        const val BASE_CARD_MS = 250f
    }
}
