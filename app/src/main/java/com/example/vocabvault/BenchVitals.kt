package com.example.vocabvault

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager

internal data class BenchVitals(
    val appMiB: Int,
    val availableMiB: Long,
    val lowMemory: Boolean,
    val battery: Int?,
    val temperature: Float?,
    val thermal: Int?
) {
    val severe get() = thermal != null && thermal >= PowerManager.THERMAL_STATUS_SEVERE
    val status get() = listOf("Normal", "Light", "Moderate", "Severe", "Critical", "Emergency", "Shutdown")
        .getOrNull(thermal ?: -1) ?: "Unavailable"
}

internal fun readBenchVitals(context: Context): BenchVitals {
    val memory = ActivityManager.MemoryInfo()
    context.getSystemService(ActivityManager::class.java)!!.getMemoryInfo(memory)
    val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val temp = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
    return BenchVitals(
        Debug.getPss().toInt() / 1024, memory.availMem / 1048576, memory.lowMemory,
        if (level >= 0 && scale > 0) level * 100 / scale else null,
        temp?.takeUnless { it == Int.MIN_VALUE }?.div(10f),
        if (Build.VERSION.SDK_INT >= 29) context.getSystemService(PowerManager::class.java)?.currentThermalStatus
        else null
    )
}
