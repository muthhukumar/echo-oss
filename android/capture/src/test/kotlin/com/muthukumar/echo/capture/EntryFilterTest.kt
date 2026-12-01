package com.muthukumar.echo.capture

import com.muthukumar.echo.engine.Dictionary
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EntryFilterTest {

    @Serializable data class Case(val text: String, val expect: String, val reason: String? = null)
    @Serializable data class Fixtures(val cases: List<Case>)

    private val dict: Dictionary by lazy {
        File(System.getProperty("echo.dict") ?: "../ime/src/main/assets/dict/en_main.ecd").inputStream().use { Dictionary.load(it) }
    }
    private val filter by lazy { EntryFilter(isEnglishWord = { dict.contains(it) }) }

    /** The same fixtures the Mac tracker's tests use (shared/capture-fixtures.json). */
    @Test fun sharedFixtures() {
        val path = System.getProperty("echo.fixtures") ?: "../../shared/capture-fixtures.json"
        val fixtures = Json { ignoreUnknownKeys = true }.decodeFromString(Fixtures.serializer(), File(path).readText())
        assertTrue(fixtures.cases.size >= 20)
        val failures = fixtures.cases.mapNotNull { c ->
            val v = filter.check(c.text)
            val got = v.kind.name.lowercase()
            if (got != c.expect || (c.reason != null && v.reason != c.reason)) "'${c.text}': expected ${c.expect}/${c.reason}, got $got/${v.reason} (score ${"%.2f".format(v.englishScore)})" else null
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun minWordsAndRatioAreSettings() {
        val strict = EntryFilter(minWords = 8, isEnglishWord = { dict.contains(it) })
        assertEquals(EntryFilter.Verdict.Kind.SKIP, strict.check("I will call you back later").kind)
        val loose = EntryFilter(englishRatio = 0.3, isEnglishWord = { dict.contains(it) })
        assertEquals(EntryFilter.Verdict.Kind.UPLOAD, loose.check("seri da I will call you").kind)
    }

    @Test fun textIsTrimmedAndCapped() {
        val v = filter.check("  " + "word ".repeat(2_000) + "  ")
        assertEquals(5_000, v.text.length)
        assertFalse(v.text.startsWith(" "))
    }

    @Test fun possessivesCountAsEnglish() {
        assertEquals(1.0, filter.check("I met the teacher’s brother today").englishScore, 0.0)
    }

    @Test fun hashIgnoresSurroundingAndRepeatedSpaces() {
        assertEquals(EntryFilter.hash("see you  at five"), EntryFilter.hash(" see you at five\n"))
        assertNotEquals(EntryFilter.hash("see you at five"), EntryFilter.hash("see you at six"))
    }

    @Test fun deduperSavesOncePerTenMinutes() {
        var now = 0L
        val d = Deduper(10 * 60_000L) { now }
        assertTrue(d.firstTime("com.whatsapp", "h"))
        now += 5 * 60_000L
        assertFalse(d.firstTime("com.whatsapp", "h"))
        assertTrue(d.firstTime("com.slack", "h"))
        now += 5 * 60_000L
        // The window counts from the first save, not from the repeat.
        assertTrue(d.firstTime("com.whatsapp", "h"))
    }
}
