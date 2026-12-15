
package com.example.vocabvault

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.util.Log
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import kotlinx.coroutines.CancellationException

private const val TAG = "DeviceAI"
private const val BYTES_PER_GIB = 1024.0 * 1024.0 * 1024.0

private const val MODEL_MEMORY_MULTIPLIER = 1.3
private const val SAFE_RAM_FRACTION = 1.0 / 3.0
private const val MAX_RAM_FRACTION = 0.5
private const val STORAGE_BUFFER_GB = 0.5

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
    UNAVAILABLE,
    ERROR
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

// Illustrative model sizes and throughput estimates.
// Actual values depend on quantization, runtime and hardware.
// Gemini Nano is managed separately through AICore.

val catalogue: List<LocalModel> = listOf(
    LocalModel("Llama 3.2 1B", 1.3, "38.5 tok/s"),
    LocalModel("Qwen 1.5B Instruct", 1.8, "32.0 tok/s"),
    LocalModel("Gemma 2B IT", 2.2, "24.5 tok/s"),
    LocalModel("Llama 3.2 3B", 2.8, "18.2 tok/s"),
    LocalModel("Mistral 7B Instruct", 4.5, "9.5 tok/s")
)

/**
 * Estimates whether a local model can fit within
 * the device's memory and storage constraints.
 *
 * This is a heuristic, not verified runtime compatibility.
 */
fun fitOf(
    model: LocalModel,
    device: DeviceFacts
): Fit {

    val requiredRamGb =
        model.fileSizeGb * MODEL_MEMORY_MULTIPLIER

    val safeRamBudgetGb =
        device.totalRamGb * SAFE_RAM_FRACTION

    val maxRamBudgetGb =
        device.totalRamGb * MAX_RAM_FRACTION

    val requiredStorageGb =
        model.fileSizeGb + STORAGE_BUFFER_GB

    return when {

        // Insufficient storage to download the model
        device.freeStorageGb < requiredStorageGb ->
            Fit.NO_ROOM

        // Model exceeds our estimated maximum RAM budget
        requiredRamGb > maxRamBudgetGb ->
            Fit.NO_ROOM

        // Model fits within recommended and available RAM
        requiredRamGb <= safeRamBudgetGb &&
                requiredRamGb <= device.freeRamGb ->
            Fit.FITS

        // Model may run, but memory pressure is expected
        else -> Fit.TIGHT
    }
}

/**
 * Reads device hardware and memory information.
 *
 * Memory and storage values are expressed in GiB.
 */
fun readDeviceFacts(context: Context): DeviceFacts {

    val manufacturer = Build.MANUFACTURER
        .replaceFirstChar { it.uppercase() }

    val modelName = Build.MODEL

    val deviceName = if (
        modelName.startsWith(
            manufacturer,
            ignoreCase = true
        )
    ) {
        modelName
    } else {
        "$manufacturer $modelName"
    }

    val chipName = if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    ) {
        Build.SOC_MODEL.takeIf {
            it.isNotBlank() &&
                    !it.equals("unknown", ignoreCase = true)
        } ?: Build.HARDWARE
    } else {
        Build.HARDWARE
    }

    val androidVersion =
        "Android ${Build.VERSION.RELEASE} " +
                "(API ${Build.VERSION.SDK_INT})"

    val activityManager =
        context.getSystemService(Context.ACTIVITY_SERVICE)
                as ActivityManager

    val memoryInfo = ActivityManager.MemoryInfo()

    activityManager.getMemoryInfo(memoryInfo)

    val totalRamGb =
        memoryInfo.totalMem / BYTES_PER_GIB

    val freeRamGb =
        memoryInfo.availMem / BYTES_PER_GIB

    val statFs = StatFs(
        Environment.getDataDirectory().path
    )

    val freeStorageGb =
        statFs.availableBytes / BYTES_PER_GIB

    return DeviceFacts(
        deviceName = deviceName,
        chipName = chipName,
        androidVersion = androidVersion,
        totalRamGb = totalRamGb,
        freeRamGb = freeRamGb,
        freeStorageGb = freeStorageGb
    )
}

/**
 * Checks actual Gemini Nano availability through
 * Google's ML Kit GenAI API and Android AICore.
 *
 * Does not rely on hardcoded RAM or OS thresholds.
 */
suspend fun checkNano(): NanoStatus {

    return try {

        val generativeModel = Generation.getClient()

        try {

            val featureStatus = generativeModel.checkStatus()

            val nanoStatus = when (featureStatus) {

                FeatureStatus.AVAILABLE ->
                    NanoStatus.AVAILABLE

                FeatureStatus.DOWNLOADABLE ->
                    NanoStatus.DOWNLOADABLE

                FeatureStatus.DOWNLOADING ->
                    NanoStatus.DOWNLOADING

                FeatureStatus.UNAVAILABLE ->
                    NanoStatus.UNAVAILABLE

                else -> NanoStatus.ERROR
            }

            Log.d(TAG, "Gemini Nano status: $nanoStatus")

            nanoStatus

        } finally {
            generativeModel.close()
        }

    } catch (e: CancellationException) {

        // Preserve structured concurrency
        throw e

    } catch (e: Exception) {

        Log.e(TAG, "Gemini Nano status check failed", e)

        NanoStatus.ERROR
    }
}
