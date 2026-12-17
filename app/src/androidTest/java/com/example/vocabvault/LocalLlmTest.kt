package com.example.vocabvault

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class LocalLlmTest {
    @Test
    fun streamsFromInstalledModel() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.getExternalFilesDir(null), "gemma.litertlm")
        assumeTrue("Push gemma.litertlm before running this test", file.isFile)
        val model = LocalLlm(context)
        try {
            val loadMs = model.load(file)
            val reply = StringBuilder()
            val stats = withTimeout(90000L) {
                model.sendMeasured("What is the capital of France? Name the city and describe it in two sentences.") {
                    reply.append(it)
                }
            }
            android.util.Log.i("GemmaTest", "${model.backend} ${loadMs}ms $stats $reply")
            assertTrue(reply.toString(), reply.contains("Paris", ignoreCase = true))
            assertTrue("Missing decoded token count: $stats", (stats.decodedTokens ?: 0) > 0)
            assertTrue("Missing decode speed: $stats", (stats.tokensPerSecond ?: 0.0) > 0)
            model.reset()
        } finally {
            model.close()
        }
    }
}
