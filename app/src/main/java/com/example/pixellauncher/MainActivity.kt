package com.example.pixellauncher

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.DisplayMetrics
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.view.WindowCompat

class MainActivity : Activity() {

    private companion object {
        const val REQ_WALLPAPER = 7
        const val CLOSE_HOLD = 140L // пауза перед сжатием карточки при выходе из приложения
    }

    private lateinit var root: FrameLayout
    private lateinit var home: HomeLayout
    private lateinit var launchAnim: LaunchAnimView
    private var overlay: FolderOverlay? = null
    private var settings: SettingsView? = null
    private var cube: CubeSheet? = null
    private var pendingClose = false
    private var pendingStart: Runnable? = null // отложенный запуск (настройка «Пауза перед запуском»)

    private val reloadRunnable = Runnable {
        closeFolder()
        loadApps()
    }

    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // при обновлении приложения приходит REMOVED+ADDED — пропускаем лишнее
            if (intent.action == Intent.ACTION_PACKAGE_REMOVED &&
                intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
            ) return
            home.removeCallbacks(reloadRunnable)
            home.postDelayed(reloadRunnable, 400)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // системные панели полностью прозрачные, без затемнения
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 28) window.navigationBarDividerColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= 30) window.isStatusBarContrastEnforced = false

        root = FrameLayout(this)
        home = HomeLayout(this)
        root.addView(home, FrameLayout.LayoutParams(-1, -1))
        launchAnim = LaunchAnimView(this)
        root.addView(launchAnim, FrameLayout.LayoutParams(-1, -1)) // всегда поверх всего
        applyAnimPrefs()
        setContentView(root)

        home.onApp = ::launch
        home.onFolder = ::openFolder
        home.onChanged = { i, d -> LayoutStore.save(this, i, d) }
        home.onBlur = { r -> if (Build.VERSION.SDK_INT >= 31) window.setBackgroundBlurRadius(r) }
        home.onAction = ::onEditAction
        home.onUninstall = ::uninstall
        home.dockPlate = Prefs.get(this, Prefs.DOCK_PLATE, true)

        IconStyle.load(this)
        Backdrop.style = Prefs.getInt(this, Prefs.WIN_STYLE, 1)
        loadApps()
        loadBackdrop()

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(pkgReceiver, f, Context.RECEIVER_EXPORTED)
        else registerReceiver(pkgReceiver, f)
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(pkgReceiver) } catch (_: Exception) {}
    }

    // ---- обои лаунчера и размытие ----

    @Suppress("DEPRECATION")
    private fun screenSize(): Pair<Int, Int> {
        val dm = DisplayMetrics()
        windowManager.defaultDisplay.getRealMetrics(dm)
        return dm.widthPixels to dm.heightPixels
    }

    private fun loadBackdrop() {
        val (w, h) = screenSize()
        val ctx = applicationContext
        Thread {
            val ok = Backdrop.load(ctx, w, h)
            runOnUiThread { if (ok) home.invalidate() else maybeAskWallpaper() }
        }.start()
    }

    /** Один раз предлагает выбрать обои для лаунчера, если система не отдала свои. */
    private fun maybeAskWallpaper() {
        val prefs = getSharedPreferences("launcher", Context.MODE_PRIVATE)
        if (prefs.getBoolean("wp_asked", false)) return
        prefs.edit().putBoolean("wp_asked", true).apply()
        AlertDialog.Builder(this)
            .setTitle("Размытие под папками и доком")
            .setMessage("Система не даёт лаунчеру прочитать обои. Выбери картинку: она станет обоями лаунчера, и фон папок и дока будет размытым.")
            .setPositiveButton("Выбрать") { _, _ -> pickWallpaper() }
            .setNegativeButton("Позже", null)
            .show()
    }

    private fun pickWallpaper() {
        val i = Intent(Intent.ACTION_GET_CONTENT)
            .setType("image/*")
            .addCategory(Intent.CATEGORY_OPENABLE)
        try {
            startActivityForResult(Intent.createChooser(i, "Обои лаунчера"), REQ_WALLPAPER)
        } catch (_: Exception) {
            Toast.makeText(this, "Нет приложения для выбора картинки", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_WALLPAPER || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val (w, h) = screenSize()
        val ctx = applicationContext
        Thread {
            val ok = Backdrop.setFromUri(ctx, uri, w, h)
            runOnUiThread {
                if (ok) home.invalidate()
                else Toast.makeText(this, "Не удалось загрузить картинку: ${Backdrop.lastError}", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    // ---- приложения ----

    private fun loadApps() {
        val apps = AppRepo.load(this)
        val (defItems, defDock) = DefaultLayout.build(apps)
        val (items, dock) = LayoutStore.restore(this, apps, defItems, defDock)
        home.setContent(items, dock)
    }

    private fun launch(a: AppInfo) {
        // Новый запуск во время анимации/паузы другого приложения: тот запуск отменяется,
        // а карточка начинает открываться из новой иконки.
        cancelPendingStart()
        if (!Prefs.get(this, Prefs.ANIM, true)) { // анимации выключены в настройках
            closeFolder()
            startApp(a)
            return
        }
        val r = RectF(LaunchSource.rect)
        if (r.isEmpty) {
            startApp(a)
            return
        }
        // иконка вырастает в карточку на весь экран, затем стартует приложение
        launchAnim.open(r, a.icon) {
            closeFolder()
            val pause = Prefs.getInt(this, Prefs.ANIM_PAUSE, 0) * 10L
            if (pause <= 0L) {
                startApp(a)
            } else {
                // карточка остаётся на экране, приложение откроется после паузы
                val run = Runnable {
                    pendingStart = null
                    startApp(a)
                }
                pendingStart = run
                home.postDelayed(run, pause)
            }
        }
    }

    private fun startApp(a: AppInfo) {
        val i = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setClassName(a.pkg, a.cls)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            // без системной анимации: её заменяет наша карточка
            startActivity(i, ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle())
            pendingClose = true
        } catch (_: Exception) {
            launchAnim.hide()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // нажали Home/жест во время запуска — запуск отменяется, карточка сжимается обратно
        if (launchAnim.opening) launchAnim.cancelOpen()
        if (pendingStart != null) { // вышли во время паузы перед запуском
            cancelPendingStart()
            launchAnim.close(RectF(LaunchSource.rect), LaunchSource.icon)
        }
    }

    override fun onPause() {
        super.onPause()
        // ушли с экрана во время анимации запуска другим путём (недавние и т.п.)
        if (launchAnim.opening) launchAnim.cancelOpen()
        if (pendingStart != null) {
            cancelPendingStart()
            launchAnim.hide()
        }
    }

    override fun onResume() {
        super.onResume()
        // вернулись из приложения — карточка сжимается обратно в иконку
        if (pendingClose) {
            pendingClose = false
            val r = RectF(LaunchSource.rect)
            if (r.isEmpty || !Prefs.get(this, Prefs.ANIM, true)) launchAnim.hide()
            else launchAnim.close(r, LaunchSource.icon, CLOSE_HOLD)
        } else if (launchAnim.isShown2 && !launchAnim.running && pendingStart == null) {
            // карточка зависла поверх рабочего стола: не убираем мгновенно, а сжимаем в иконку
            val r = RectF(LaunchSource.rect)
            if (r.isEmpty || !Prefs.get(this, Prefs.ANIM, true)) launchAnim.hide()
            else launchAnim.close(r, LaunchSource.icon, CLOSE_HOLD)
        }
    }

    private fun uninstall(a: AppInfo) {
        try {
            startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.pkg}")))
        } catch (_: Exception) {
            Toast.makeText(this, "Не удалось удалить", Toast.LENGTH_SHORT).show()
        }
    }

    private fun onEditAction(i: Int) {
        when (i) {
            0 -> Toast.makeText(this, "Комплект — скоро", Toast.LENGTH_SHORT).show()
            1 -> openCube()
            2 -> Toast.makeText(this, "Куб взаимодействия — скоро", Toast.LENGTH_SHORT).show()
            else -> openSettings()
        }
    }

    // ---- куб настройки ----

    private fun openCube() {
        if (cube != null) return
        home.exitEdit() // выходим из режима редактирования, чтобы видеть рабочий стол
        val v = CubeSheet(this, object : CubeSheet.Host {
            override fun onWindowStyle(style: Int) {
                Backdrop.style = style
                home.invalidate()
            }

            override fun onIconsChanged(commit: Boolean) {
                IconStyle.load(this@MainActivity)
                loadApps() // иконки перерисовываются с новым скруглением, размером и цветом
            }

            override fun onIconSize(v: Int) {
                IconStyle.size = IconStyle.sizeOf(v)
                home.refreshIcons()
            }

            override fun close() = closeCube()
        })
        cube = v
        root.addView(v, root.indexOfChild(launchAnim), FrameLayout.LayoutParams(-1, -1))
        v.alpha = 0f
        v.translationY = resources.displayMetrics.heightPixels * 0.05f
        v.animate().alpha(1f).translationY(0f).setDuration(240).start()
    }

    private fun closeCube() {
        val v = cube ?: return
        cube = null
        v.animate().alpha(0f).translationY(resources.displayMetrics.heightPixels * 0.04f)
            .setDuration(180).withEndAction { root.removeView(v) }.start()
    }

    // ---- экран настроек ----

    private fun openSettings() {
        if (settings != null) return
        val v = SettingsView(this, object : SettingsView.Host {
            override fun pickWallpaper() = this@MainActivity.pickWallpaper()

            override fun resetLayout() {
                LayoutStore.clear(this@MainActivity)
                loadApps()
                Toast.makeText(this@MainActivity, "Расположение сброшено", Toast.LENGTH_SHORT).show()
            }

            override fun openLocale() {
                try { startActivity(Intent(Settings.ACTION_LOCALE_SETTINGS)) } catch (_: Exception) {}
            }

            override fun openHomeSettings() {
                try { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) } catch (_: Exception) {}
            }

            override fun onSettingChanged() = applyPrefs()
        })
        settings = v
        root.addView(v, root.indexOfChild(launchAnim), FrameLayout.LayoutParams(-1, -1))
        setLightBars(true) // светлый фон — тёмные значки в статус-баре
        v.alpha = 0f
        v.translationY = resources.displayMetrics.heightPixels * 0.04f
        v.animate().alpha(1f).translationY(0f).setDuration(240).start()
    }

    private fun closeSettings() {
        val v = settings ?: return
        settings = null
        setLightBars(false)
        v.animate().alpha(0f).translationY(resources.displayMetrics.heightPixels * 0.03f)
            .setDuration(180).withEndAction { root.removeView(v) }.start()
    }

    private fun setLightBars(light: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.isAppearanceLightStatusBars = light
        c.isAppearanceLightNavigationBars = light
    }

    private fun applyAnimPrefs() {
        val sp = Prefs.getInt(this, Prefs.ANIM_SPEED, 50)
        launchAnim.speed = Math.pow(2.0, (sp - 50) / 50.0).toFloat()
        launchAnim.heavy = Prefs.getInt(this, Prefs.ANIM_HEAVY, 0) / 100f
        launchAnim.radiusK = Prefs.getInt(this, Prefs.ANIM_RADIUS, 50) / 50f
        launchAnim.startW = Prefs.getInt(this, Prefs.ANIM_W, 56) / 100f
        launchAnim.startH = Prefs.getInt(this, Prefs.ANIM_H, 31) / 100f
        launchAnim.zoom = Prefs.getInt(this, Prefs.ANIM_ZOOM, 100) / 100f
    }

    private fun cancelPendingStart() {
        pendingStart?.let { home.removeCallbacks(it) }
        pendingStart = null
    }

    private fun applyPrefs() {
        home.dockPlate = Prefs.get(this, Prefs.DOCK_PLATE, true)
        applyAnimPrefs()
        home.invalidate()
    }

    private fun openFolder(f: FolderItem) {
        closeFolder()
        overlay = FolderOverlay(this, f, ::launch, ::closeFolder).also {
            root.addView(it, 1, FrameLayout.LayoutParams(-1, -1)) // над рабочим столом, под анимацией
        }
    }

    private fun closeFolder() {
        overlay?.let { root.removeView(it) }
        overlay = null
    }

    private fun back() {
        when {
            settings != null -> if (settings?.handleBack() != true) closeSettings()
            cube != null -> closeCube()
            launchAnim.opening -> launchAnim.cancelOpen() // вышли во время запуска — не запускаем
            pendingStart != null -> { // вышли во время паузы: приложение не запускаем
                cancelPendingStart()
                launchAnim.close(RectF(LaunchSource.rect), LaunchSource.icon)
            }
            pendingClose && launchAnim.isShown2 -> {
                // вышли, пока приложение ещё грузится под полноэкранной карточкой
                pendingClose = false
                launchAnim.close(RectF(LaunchSource.rect), LaunchSource.icon, CLOSE_HOLD)
            }
            overlay != null -> closeFolder()
            home.editing -> home.exitEdit()
            else -> home.goToFirstPage()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = back()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        closeSettings() // Home закрывает экран настроек целиком
        closeCube()
        back() // нажатие Home
    }
}
