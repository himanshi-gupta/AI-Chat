package com.example.vocabvault

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class DeviceFacts(
    val deviceName: String,
    val chipName: String,
    val androidVersion: String,
    val totalRamGb: Double,
    val freeRamGb: Double,
    val freeStorageGb: Double
)

enum class NanoStatus {
    AVAILABLE,
    DOWNLOADABLE,
    DOWNLOADING,
    UNAVAILABLE
}

enum class Fit {
    FITS,
    TIGHT,
    NO_ROOM
}

data class LocalModel(
    val name: String,
    val fileSizeGb: Double,
    val speedBenchmark: String
)

val catalogue: List<LocalModel> = listOf(
    LocalModel("Gemini Nano 1.0", 1.2, "45.0 tok/s"),
    LocalModel("Llama 3.2 1B", 1.3, "38.5 tok/s"),
    LocalModel("Qwen 1.5B Instruct", 1.8, "32.0 tok/s"),
    LocalModel("Gemma 2B IT", 2.2, "24.5 tok/s"),
    LocalModel("Llama 3.2 3B", 2.8, "18.2 tok/s"),
    LocalModel("Mistral 7B Instruct", 4.5, "9.5 tok/s")
)

fun fitOf(model: LocalModel, device: DeviceFacts): Fit {
    val requiredRamGb = model.fileSizeGb * 1.3
    val safeRamBudgetGb = device.totalRamGb / 3.0
    val hasStorage = device.freeStorageGb >= model.fileSizeGb

    return when {
        requiredRamGb <= safeRamBudgetGb && hasStorage -> Fit.FITS
        requiredRamGb <= (device.totalRamGb * 0.5) && hasStorage -> Fit.TIGHT
        else -> Fit.NO_ROOM
    }
}

fun readDeviceFacts(context: Context): DeviceFacts {
    val manufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
    val modelName = Build.MODEL
    val deviceName = if (modelName.startsWith(manufacturer, ignoreCase = true)) modelName else "$manufacturer $modelName"

    val chipName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Build.SOC_MODEL.takeIf { it.isNotBlank() && it != "unknown" }
            ?: Build.HARDWARE
    } else {
        Build.HARDWARE
    }

    val androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

    val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val memoryInfo = ActivityManager.MemoryInfo()
    activityManager?.getMemoryInfo(memoryInfo)

    val totalRamBytes = memoryInfo.totalMem.toDouble()
    val freeRamBytes = memoryInfo.availMem.toDouble()
    val totalRamGb = totalRamBytes / (1024.0 * 1024.0 * 1024.0)
    val freeRamGb = freeRamBytes / (1024.0 * 1024.0 * 1024.0)

    val statFs = StatFs(Environment.getDataDirectory().path)
    val freeStorageBytes = statFs.availableBytes.toDouble()
    val freeStorageGb = freeStorageBytes / (1024.0 * 1024.0 * 1024.0)

    return DeviceFacts(
        deviceName = deviceName,
        chipName = chipName,
        androidVersion = androidVersion,
        totalRamGb = totalRamGb,
        freeRamGb = freeRamGb,
        freeStorageGb = freeStorageGb
    )
}

suspend fun checkNano(context: Context): NanoStatus = withContext(Dispatchers.IO) {
    delay(1000L)
    val facts = readDeviceFacts(context)
    when {
        facts.totalRamGb >= 11.5 && Build.VERSION.SDK_INT >= 34 -> NanoStatus.AVAILABLE
        facts.totalRamGb >= 7.5 && Build.VERSION.SDK_INT >= 33 -> NanoStatus.DOWNLOADABLE
        else -> NanoStatus.UNAVAILABLE
    }
}
