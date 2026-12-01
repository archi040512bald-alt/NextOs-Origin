package com.example.pixellauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View

/**
 * Слой анимации запуска/закрытия приложения поверх рабочего стола.
 * Само движение считает LaunchMotion; здесь — таймер и состояние.
 *
 * Время считается по часам, а не через ValueAnimator, поэтому анимация не зависит от
 * системной настройки «Масштаб анимации».
 */
class LaunchAnimView(ctx: Context) : View(ctx) {

    private enum class Mode { NONE, OPEN, CLOSE }

    private val motion = LaunchMotion()
    private val from = RectF()
    private var icon: Bitmap? = null

    private var mode = Mode.NONE
    private var startTime = 0L

    // Отсчёт анимации начинается с ПЕРВОЙ реально нарисованной кадра. Если окно в момент старта ещё
    // не видно (приложение закрывают, лаунчер возвращается на экран), анимация не «проматывается» вхолостую.
    private var started = false
    private var beginTime = 0L

    // Пауза перед сжатием при закрытии «с полного экрана». В момент выхода поверх лаунчера ещё может
    // висеть окно запускаемого приложения; без паузы сжатие проигрывается под ним и пользователь его не видит.
    private var holdMs = 0L
    private var onEnd: (() -> Unit)? = null

    var speed: Float
        get() = motion.speed
        set(v) { motion.speed = v }
    var heavy: Float
        get() = motion.heavy
        set(v) { motion.heavy = v }
    var radiusK: Float
        get() = motion.radiusK
        set(v) { motion.radiusK = v }
    var startW: Float
        get() = motion.startW
        set(v) { motion.startW = v }
    var startH: Float
        get() = motion.startH
        set(v) { motion.startH = v }

    init {
        visibility = GONE
        isClickable = false // касания мимо карточки проходят к рабочему столу (см. onTouchEvent)
    }

    val isShown2: Boolean get() = visibility == VISIBLE
    val running: Boolean get() = mode != Mode.NONE

    /** Идёт анимация запуска (приложение ещё не стартовало). */
    val opening: Boolean get() = mode == Mode.OPEN

    private val tick = object : Runnable {
        override fun run() {
            if (mode == Mode.NONE) return
            if (!started) {
                // ждём, пока окно покажут; если так и не показали — не держим карточку
                if (SystemClock.uptimeMillis() - beginTime > 1500L) hide() else postOnAnimation(this)
                return
            }
            val el = SystemClock.uptimeMillis() - startTime - (if (mode == Mode.CLOSE) holdMs else 0L)
            if (el < 0L) { // удерживаем полноэкранную карточку
                invalidate()
                postOnAnimation(this)
                return
            }
            val t = el.toFloat() * motion.speed.coerceAtLeast(0.1f)
            val total: Float
            if (mode == Mode.OPEN) {
                motion.updateOpen(t)
                total = motion.openTotal()
            } else {
                motion.updateClose(t)
                total = motion.closeTotal()
            }
            invalidate()
            if (t >= total) finish() else postOnAnimation(this)
        }
    }

    private fun begin(m: Mode, end: () -> Unit) {
        removeCallbacks(tick)
        mode = m
        onEnd = end
        visibility = VISIBLE
        started = false
        beginTime = SystemClock.uptimeMillis()
        startTime = beginTime
        if (m == Mode.OPEN) motion.updateOpen(0f) else motion.updateClose(0f)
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
        motion.reset()
        begin(Mode.OPEN, onFull)
    }

    /** Закрытие: с полного экрана обратно в прямоугольник иконки. */
    fun close(toRect: RectF, bmp: Bitmap?, hold: Long = 0L) {
        if (mode == Mode.CLOSE) return // закрытие уже идёт — не перезапускаем
        from.set(toRect)
        icon = bmp
        holdMs = hold
        motion.startClose(1f, -1f)
        begin(Mode.CLOSE) { hide() }
    }

    /**
     * Отмена запуска (Home, «назад» или жест во время анимации): приложение НЕ стартует,
     * карточка возвращается в иконку с того места, где была.
     */
    fun cancelOpen() {
        if (mode != Mode.OPEN) return
        if (!motion.cardVisible) { // карточки ещё нет, только «вспухшая» иконка
            hide()
            return
        }
        holdMs = 0L
        motion.startClose(motion.ew, motion.eh)
        begin(Mode.CLOSE) { hide() } // begin обнуляет отложенный запуск приложения
    }

    fun hide() {
        removeCallbacks(tick)
        mode = Mode.NONE
        onEnd = null
        visibility = GONE
        motion.reset()
    }

    private val hit = RectF()

    /**
     * Карточка поглощает касания только там, где она закрывает экран. Всё остальное достаётся
     * иконкам под ней, поэтому другое приложение можно запустить прямо во время анимации.
     */
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_DOWN) return true // продолжение уже принятого касания
        if (mode == Mode.NONE && !motion.cardVisible) return false
        motion.currentRect(from, width.toFloat(), height.toFloat(), hit)
        return hit.contains(e.x, e.y)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        if (!started && mode != Mode.NONE) { // первый реально показанный кадр — с него идёт время анимации
            started = true
            startTime = SystemClock.uptimeMillis()
        }
        if (mode == Mode.NONE && !motion.cardVisible) return
        motion.draw(c, from, width.toFloat(), height.toFloat(), icon)
    }
}
