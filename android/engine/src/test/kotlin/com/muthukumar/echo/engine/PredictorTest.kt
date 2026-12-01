package com.muthukumar.echo.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictorTest {
    private val clock = TestData.Clock()
    private val history = UserHistory(clock)
    private val p = Predictor(TestData.dict, history)
    private val S = UserHistory.SENTENCE_START

    private fun commit(vararg words: String) {
        var p2: String? = null
        var p1: String? = S
        for (w in words) { history.learn(w, p1, p2); p2 = p1; p1 = w }
    }

    @Test fun `common typos are autocorrected`() {
        assertEquals("receive", p.suggest("recieve", "to", "want").autoCorrection?.word)
        assertEquals("the", p.suggest("teh", "of", null).autoCorrection?.word)
        assertEquals("definitely", p.suggest("definately", "will", "I").autoCorrection?.word)
        assertEquals("don't", p.suggest("dont", "I", S).autoCorrection?.word)
        assertEquals("tomorrow", p.suggest("tomorow", "see", "will").autoCorrection?.word)
    }

    @Test fun `case follows what was typed`() {
        assertEquals("Tomorrow", p.suggest("Tomorow", S, null).autoCorrection?.word)
        assertEquals("I", p.suggest("i", S, null).autoCorrection?.word)
        assertEquals("Monday", p.suggest("monday", "before", "timeline").autoCorrection?.word)
    }

    @Test fun `valid words are left alone`() {
        for (w in listOf("form", "from", "there", "their", "ill", "cat")) {
            assertNull(w, p.suggest(w, "the", null).autoCorrection)
        }
    }

    @Test fun `names and Tanglish are not forced into English words`() {
        for (w in listOf("machan", "Priya", "Arjun")) {
            assertNull(w, p.suggest(w, "ok", null).autoCorrection)
        }
    }

    @Test fun `a word you kept once is not corrected again`() {
        assertEquals("I'll", p.suggest("illa", "ok", null).autoCorrection?.word)
        commit("illa") // you pressed backspace to undo, so "illa" was committed as typed
        assertNull(p.suggest("illa", "ok", null).autoCorrection)
    }

    @Test fun `off never corrects`() {
        assertNull(p.suggest("recieve", "to", null, AutocorrectStrength.OFF).autoCorrection)
    }

    @Test fun `undone corrections are not repeated`() {
        assertNull(p.suggest("recieve", "to", null, noCorrect = setOf("recieve")).autoCorrection)
    }

    @Test fun `a new word appears in suggestions after two uses`() {
        commit("illa", "da")
        assertFalse(p.suggest("ill", "no", null).candidates.any { it.word == "illa" })
        commit("illa", "machan")
        assertTrue(p.suggest("ill", "no", null).candidates.take(5).any { it.word == "illa" })
        assertTrue(p.isKnown("illa"))
    }

    @Test fun `a word used three times is never autocorrected`() {
        assertEquals("definitely", p.suggest("definately", "will", null).autoCorrection?.word)
        repeat(3) { commit("definately") }
        assertNull(p.suggest("definately", "will", null).autoCorrection)
        repeat(3) { commit("da") }
        assertNull(p.suggest("da", "ok", null, AutocorrectStrength.AGGRESSIVE).autoCorrection)
    }

    @Test fun `next word comes from personal phrases first`() {
        repeat(3) { commit("see", "you", "tomorrow", "machan") }
        assertEquals("machan", p.nextWords("tomorrow", "you").first())
        assertEquals("tomorrow", p.nextWords("you", "see").first())
    }

    @Test fun `next word falls back to bundled bigrams`() {
        val next = p.nextWords("thank", null)
        assertTrue(next.toString(), "you" in next)
        assertEquals(3, next.size)
        assertEquals(3, p.nextWords(null, null).size)
    }

    @Test fun `recent use outweighs old use`() {
        repeat(4) { commit("send", "the", "deck") }
        clock.advanceDays(200)
        repeat(3) { commit("send", "the", "doc") }
        assertTrue(history.trigramWeight("send", "the", "doc") > history.trigramWeight("send", "the", "deck"))
    }

    @Test fun `completion ranks with the previous word`() {
        repeat(3) { commit("q4", "deck", "review") }
        val s = p.suggest("re", "deck", "q4")
        assertEquals("review", s.candidates.first().word)
    }

    @Test fun `forgetting a word removes it everywhere`() {
        repeat(2) { commit("illa", "da") }
        history.forget("illa")
        assertFalse(p.isKnown("illa"))
        assertFalse(history.successors(null, S).contains("illa"))
    }

    @Test fun `strip puts what space commits in the middle`() {
        val s = p.suggest("recieve", "to", null)
        assertEquals(listOf("recieve", "receive"), s.strip().take(2))
        val t = p.suggest("the", "of", null)
        assertEquals("the", t.strip()[1])
    }
}
