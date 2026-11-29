package com.example.pixellauncher

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/** Характеристики телефона пользователя для экрана «О телефоне». */
object DeviceInfo {

    private val RU = Locale("ru")

    // Коды чипов → маркетинговые названия (часть самых распространённых)
    private val SOC = mapOf(
        "SM8750" to "Snapdragon® 8 Elite",
        "SM8650" to "Snapdragon® 8 Gen 3",
        "SM8635" to "Snapdragon® 8s Gen 3",
        "SM8550" to "Snapdragon® 8 Gen 2",
        "SM8475" to "Snapdragon® 8+ Gen 1",
        "SM8450" to "Snapdragon® 8 Gen 1",
        "SM8350" to "Snapdragon® 888",
        "SM8250" to "Snapdragon® 865",
        "SM7675" to "Snapdragon® 7+ Gen 3",
        "SM7550" to "Snapdragon® 7 Gen 3",
        "SM7475" to "Snapdragon® 7+ Gen 2",
        "SM7450" to "Snapdragon® 7 Gen 1",
        "SM7435" to "Snapdragon® 7s Gen 2",
        "SM6475" to "Snapdragon® 6 Gen 3",
        "SM6450" to "Snapdragon® 6 Gen 1",
        "SM6375" to "Snapdragon® 695",
        "SM4450" to "Snapdragon® 4 Gen 2",
        "MT6991" to "Dimensity 9400",
        "MT6989" to "Dimensity 9300",
        "MT6985" to "Dimensity 9200",
        "MT6897" to "Dimensity 8300"
    )

    fun deviceName(ctx: Context): String {
        val set = try {
            Settings.Global.getString(ctx.contentResolver, "device_name")
        } catch (_: Exception) {
            null
        }
        if (!set.isNullOrBlank()) return set
        val man = Build.MANUFACTURER
        val mod = Build.MODEL
        return if (mod.startsWith(man, ignoreCase = true)) mod else "$man $mod"
    }

    fun processor(): String {
        val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL.orEmpty() else ""
        val man = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MANUFACTURER.orEmpty() else ""
        val name = SOC[soc.uppercase()]
            ?: listOf(man, soc).filter { it.isNotBlank() && it != "unknown" }.joinToString(" ")
                .ifBlank { Build.HARDWARE }
        val cores = Runtime.getRuntime().availableProcessors()
        val freq = maxFreqGhz()?.let { String.format(RU, "%.2f ГГц ", it) } ?: ""
        return "$freq$name, $cores ядер"
    }

    private fun maxFreqGhz(): Double? {
        var max = 0L
        for (i in 0 until Runtime.getRuntime().availableProcessors()) {
            try {
                val v = File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong()
                if (v > max) max = v
            } catch (_: Exception) {
            }
        }
        return if (max > 0) max / 1_000_000.0 else null
    }

    /** Оперативная память, округлённая до «магазинного» значения (8, 12, 16 ГБ…). */
    fun ram(ctx: Context): String {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val gb = mi.totalMem / 1024.0 / 1024.0 / 1024.0
        val std = listOf(1, 2, 3, 4, 6, 8, 10, 12, 16, 18, 20, 24, 32).firstOrNull { it >= gb } ?: gb.roundToInt()
        return "$std ГБ"
    }

    /** Встроенная память, округлённая до 64/128/256/512/1024 ГБ. */
    fun storageTotal(): String {
        val gb = StatFs(Environment.getDataDirectory().path).totalBytes / 1e9
        val std = listOf(8, 16, 32, 64, 128, 256, 512, 1024, 2048).firstOrNull { it >= gb } ?: gb.roundToInt()
        return if (std >= 1024) "${std / 1024} ТБ" else "$std ГБ"
    }

    fun storageFree(): String {
        val gb = StatFs(Environment.getDataDirectory().path).availableBytes / 1e9
        return if (gb < 10) String.format(RU, "%.1f ГБ", gb) else "${gb.roundToInt()} ГБ"
    }

    /** Ёмкость батареи: из профиля питания системы, иначе — оценка по текущему заряду. */
    fun battery(ctx: Context): String {
        try {
            val cls = Class.forName("com.android.internal.os.PowerProfile")
            val pp = cls.getConstructor(Context::class.java).newInstance(ctx)
            val cap = cls.getMethod("getBatteryCapacity").invoke(pp) as Double
            if (cap > 500) return "${cap.roundToInt()} мА·ч"
        } catch (_: Throwable) {
        }
        try {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val counter = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) // мкА·ч
            val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (counter > 0 && pct in 5..100) {
                val mah = counter / 1000.0 / (pct / 100.0)
                return "≈ ${((mah / 100.0).roundToInt() * 100)} мА·ч"
            }
        } catch (_: Throwable) {
        }
        return "—"
    }

    fun android(): String = "Android ${Build.VERSION.RELEASE}"

    fun screen(ctx: Context): String {
        val dm = ctx.resources.displayMetrics
        return "${dm.widthPixels}×${dm.heightPixels}"
    }
}
