package com.muthukumar.echo.learn

import com.muthukumar.echo.learn.Diff.Op
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DiffTest {
    private fun render(a: String, b: String) = Diff.words(a, b).joinToString("") {
        when (it.op) { Op.SAME -> it.text; Op.DEL -> "[-${it.text.trim()}-]"; Op.INS -> "{+${it.text.trim()}+}" }
    }

    @Test fun marksDeletionsInsertionsAndCase() {
        assertEquals("We need to discuss[-about-] the timeline before[-monday-]{+Monday.+}",
            render("We need to discuss about the timeline before monday", "We need to discuss the timeline before Monday."))
        assertEquals("[-i-]{+I+} will[-revert-]{+get+} back", render("i will revert back", "I will get back"))
    }

    @Test fun punctuationIsItsOwnToken() {
        assertEquals("send the deck[-,-]{+?+}", render("send the deck,", "send the deck?"))
        assertEquals("I[-didnt-]{+didn't+} go", render("I didnt go", "I didn't go"))
    }

    @Test fun keepingAllNewSegmentsRebuildsTheCorrection() {
        val a = "Can you send me the updated deck, i didnt received it yet"
        val b = "Can you send me the updated deck? I didn't receive it yet."
        val rebuilt = Diff.words(a, b).filter { it.op != Op.DEL }.joinToString("") { it.text }
        assertEquals(b.replace(" ", ""), rebuilt.replace(" ", ""))
        assertFalse(Diff.hasChanges(a, a))
    }
}
