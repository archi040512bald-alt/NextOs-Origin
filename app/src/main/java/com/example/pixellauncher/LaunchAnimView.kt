package com.example.pixellauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View

/**
 * Слой анимаций запуска/закрытия приложений поверх рабочего стола.
 *
 * Карточек может быть несколько одновременно: если во время запуска одного приложения нажали
 * другое, первая карточка сжимается обратно в свою иконку, а из новой иконки в то же время
 * раскрывается следующая.
 *
 * Само движение считает LaunchMotion (у каждой карточки своя копия). Время идёт по часам,
 * а не через ValueAnimator, поэтому не зависит от системного «Масштаба анимации».
 */
class LaunchAnimView(ctx: Context) : View(ctx) {

    private enum class Mode { NONE, OPEN, CLOSE }

    /** Одна карточка. NONE + cardVisible — стоит на весь экран и ждёт (приложение запускается). */
    private class Layer(val motion: LaunchMotion) {
        val from = RectF()
        var icon: Bitmap? = null
        var mode = Mode.NONE
        var startTime = 0L
        var started = false     // отсчёт — с первого реально нарисованного кадра
        var beginTime = 0L
        var holdMs = 0L         // пауза перед сжатием (когда выходим из запускаемого приложения)
        var byClose = false
        var onEnd: (() -> Unit)? = null
    }

    private val layers = ArrayList<Layer>()
    private val hit = RectF()

    // настройки (копируются в каждую новую карточку)
    var speed = 1f
    var heavy = 0f
    var radiusK = 1f
    var startW = 0.56f
    var startH = 0.31f
    var zoom = 1f

    init {
        visibility = GONE
        isClickable = false // касания мимо карточек проходят к рабочему столу (см. onTouchEvent)
    }

    val isShown2: Boolean get() = visibility == VISIBLE
    val running: Boolean get() = layers.any { it.mode != Mode.NONE }

    /** Идёт анимация запуска (приложение ещё не стартовало). */
    val opening: Boolean get() = layers.any { it.mode == Mode.OPEN }

    private fun newLayer(): Layer {
        val m = LaunchMotion()
        m.speed = speed
        m.heavy = heavy
        m.radiusK = radiusK
        m.startW = startW
        m.startH = startH
        m.zoom = zoom
        return Layer(m)
    }

    private val tick = object : Runnable {
        override fun run() {
            if (layers.isEmpty()) return
            val now = SystemClock.uptimeMillis()
            var active = false
            for (l in layers.toList()) { // копия: колбэки могут менять список
                if (l.mode == Mode.NONE) continue
                if (!l.started) {
                    // ждём первого показанного кадра; если окно так и не показали — убираем карточку
                    if (now - l.beginTime > 1500L) removeLayer(l) else active = true
                    continue
                }
                val el = now - l.startTime - (if (l.mode == Mode.CLOSE) l.holdMs else 0L)
                if (el < 0L) { // удерживаем полноэкранную карточку
                    active = true
                    continue
                }
                val t = el.toFloat() * l.motion.speed.coerceAtLeast(0.1f)
                val total: Float
                if (l.mode == Mode.OPEN) {
                    l.motion.updateOpen(t)
                    total = l.motion.openTotal()
                } else {
                    l.motion.updateClose(t)
                    total = l.motion.closeTotal()
                }
                if (t >= total) finish(l) else active = true
            }
            invalidate()
            if (active) postOnAnimation(this)
        }
    }

    private fun start(l: Layer, m: Mode, end: (() -> Unit)?) {
        l.mode = m
        l.onEnd = end
        l.started = false
        l.beginTime = SystemClock.uptimeMillis()
        l.startTime = l.beginTime
        if (m == Mode.OPEN) l.motion.updateOpen(0f) else l.motion.updateClose(0f)
        visibility = VISIBLE
        invalidate()
        removeCallbacks(tick)
        postOnAnimation(tick)
    }

    private fun finish(l: Layer) {
        if (l.mode == Mode.OPEN) {
            // раскрылась на весь экран: остаётся и ждёт, пока приложение покажется
            l.mode = Mode.NONE
            val cb = l.onEnd
            l.onEnd = null
            cb?.invoke()
        } else {
            removeLayer(l)
        }
    }

    private fun removeLayer(l: Layer) {
        layers.remove(l)
        if (layers.isEmpty()) {
            removeCallbacks(tick)
            visibility = GONE
        }
        invalidate()
    }

    /** Предыдущую карточку сжимаем обратно в её иконку (запуск при этом отменяется). */
    private fun toClosing(l: Layer) {
        when {
            l.mode == Mode.CLOSE -> Unit // уже сжимается
            l.mode == Mode.OPEN && !l.motion.cardVisible -> removeLayer(l) // была только «вспухшая» иконка
            else -> {
                val w = if (l.mode == Mode.OPEN) l.motion.ew else 1f
                val h = if (l.mode == Mode.OPEN) l.motion.eh else -1f
                l.holdMs = 0L
                l.motion.startClose(w, h)
                start(l, Mode.CLOSE, null) // begin обнуляет отложенный запуск приложения
            }
        }
    }

    /** Запуск: из прямоугольника иконки (координаты экрана) на весь экран. */
    fun open(fromRect: RectF, bmp: Bitmap, onFull: () -> Unit) {
        // анимация закрытия прошлой карточки идёт одновременно с открытием новой
        for (l in layers.toList()) toClosing(l)
        val l = newLayer()
        l.from.set(fromRect)
        l.icon = bmp
        l.motion.reset()
        layers.add(l) // новая — сверху
        start(l, Mode.OPEN, onFull)
    }

    /** Закрытие: полноэкранная карточка сжимается обратно в иконку (после выхода из приложения). */
    fun close(toRect: RectF, bmp: Bitmap?, hold: Long = 0L) {
        val now = SystemClock.uptimeMillis()
        // повторный вызов (back + onResume) не создаёт вторую карточку
        if (layers.any { it.byClose && it.mode == Mode.CLOSE && now - it.beginTime < 800L }) return
        val l = layers.lastOrNull { it.mode == Mode.NONE && it.motion.cardVisible } ?: newLayer().also {
            it.from.set(toRect)
            it.icon = bmp
            it.motion.reset()
            layers.add(it)
        }
        l.byClose = true
        l.holdMs = hold
        l.motion.startClose(1f, -1f)
        start(l, Mode.CLOSE, null)
    }

    /**
     * Отмена запуска (Home, «назад» или жест во время анимации): приложение НЕ стартует,
     * карточка возвращается в иконку с того места, где была.
     */
    fun cancelOpen() {
        for (l in layers.toList()) if (l.mode == Mode.OPEN) toClosing(l)
    }

    fun hide() {
        removeCallbacks(tick)
        layers.clear()
        visibility = GONE
        invalidate()
    }

    /**
     * Карточка поглощает касания только там, где она закрывает экран. Всё остальное достаётся
     * иконкам под ней, поэтому другое приложение можно запустить прямо во время анимации.
     */
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_DOWN) return true // продолжение уже принятого касания
        for (l in layers) {
            l.motion.currentRect(l.from, width.toFloat(), height.toFloat(), hit)
            if (hit.contains(e.x, e.y)) return true
        }
        return false
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        for (l in layers) {
            if (!l.started && l.mode != Mode.NONE) { // первый реально показанный кадр — с него идёт время
                l.started = true
                l.startTime = now
            }
        }
        val w = width.toFloat()
        val h = height.toFloat()
        for (l in layers) {
            if (l.mode == Mode.NONE && !l.motion.cardVisible) continue
            l.motion.draw(c, l.from, w, h, l.icon)
        }
    }
}
