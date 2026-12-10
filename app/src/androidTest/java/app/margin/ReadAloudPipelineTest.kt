package app.margin

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.margin.tts.ReadAloud
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end read-aloud against the fake tone engine (module :testengine), which must be
 * installed on the device. Checks playback starts, the word highlight walks forward through
 * real words of the source, and reading ends on its own.
 */
@RunWith(AndroidJUnit4::class)
class ReadAloudPipelineTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as MarginApp

    private fun run(voice: String, expectExact: Boolean) = runBlocking {
        val source = "# Title\n\nOne **two** three. Four [[five|five]] six.\n\n- seven eight\n"
        val seen = LinkedHashSet<String>()
        withContext(Dispatchers.Main) {
            app.settings.setTtsEngine("app.margin.testengine")
            app.settings.setTtsVoice(voice)
            app.settings.setTtsRate(2.0f)
            app.readAloud.onVoiceSettingsChanged()
            app.readAloud.start("test.md", "Test", source, 0)
        }
        withTimeout(240_000) {
            var played = false
            while (true) {
                val (status, h) = withContext(Dispatchers.Main) { app.readAloud.status.value to app.readAloud.highlight.value }
                if (status == ReadAloud.Status.PLAYING) played = true
                h?.word?.let { seen.add(source.substring(it.first, it.last + 1)) }
                if (played && status == ReadAloud.Status.IDLE) break
                delay(20)
            }
        }
        val words = listOf("Title", "One", "two", "three", "Four", "five", "six", "seven", "eight")
        // At 30 Hz polling every word is long enough to be seen at least once.
        assertEquals(words.filter { it in seen }, seen.filter { it in words })
        assertTrue("saw only $seen", seen.containsAll(words))
        assertEquals(expectExact, withContext(Dispatchers.Main) { app.readAloud.exactTiming.value })
    }

    @Test fun exactTimingVoice() = run("tone-exact", expectExact = true)

    @Test fun estimatedTimingVoice() = run("tone-estimated", expectExact = false)
}
