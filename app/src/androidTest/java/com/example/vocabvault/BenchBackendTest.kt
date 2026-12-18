package com.example.vocabvault

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class BenchBackendTest {
    @Test fun cpuProbe() = checkProbe(BenchBackend.CPU)
    @Test fun gpuProbe() {
        // Opt in only when diagnosing a GPU. Some devices can initialize but cannot decode.
        assumeTrue(InstrumentationRegistry.getArguments().getString("probeGpu") == "true")
        checkProbe(BenchBackend.GPU)
    }

    @Test fun automaticBench() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.getExternalFilesDir(null), "gemma-270m-int8.litertlm")
        assumeTrue(file.isFile)
        val result = measureModel(context, ModelFile(file, file.length()), BenchBackend.AUTO) {}
        android.util.Log.i("BenchProbe", "${result.backend} ${result.passed}/${probes.size} speed=${result.speed} failures=${result.failures.size} ${result.fallbackReason}")
        assertTrue(result.answers.size == probes.size)
        assertTrue(result.answers.first().isNotBlank() && !result.answers.first().startsWith("Failed"))
    }

    private fun checkProbe(mode: BenchBackend) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.getExternalFilesDir(null), "gemma-270m-int8.litertlm")
        assumeTrue(file.isFile)
        val model = LocalLlm(context, benchmarkMode = true)
        try {
            val load = model.load(file, mode)
            val answer = StringBuilder()
            val stats = timedRequest(30) {
                model.sendMeasured(probes.first().question, limit = 32) { answer.append(it) }
            }.getOrThrow()
            android.util.Log.i("BenchProbe", "$mode ${load}ms $stats ${answer.take(60)}")
            assertTrue(model.backend == mode.label)
            assertTrue(answer.isNotBlank())
            assertTrue((stats.decodedTokens ?: 0) <= 32)
        } finally {
            model.close()
        }
    }
}
