package com.muthukumar.echo.learn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AttemptTest {
    private val original = "i will revert back to you by tomorrow evening, kindly do the needful"
    private val issues = listOf(
        Issue("revert back", "get back", "indian-english", Severity.MAJOR, ""),
        Issue(", kindly do the needful", ".", "indian-english", Severity.MAJOR, ""),
        Issue("i", "I", "capitalization", Severity.STYLE, ""),
    )

    @Test fun countsWhatMyFixAlreadyHandled() {
        val r = Attempt.check(original, "I will get back to you by tomorrow evening", issues)
        assertEquals(3, r.total)
        assertEquals(listOf("revert back", "i"), r.caught.map { it.original })
        assertEquals(1, r.missed.size)
    }

    @Test fun unchangedOrEmptyAttemptCatchesNothing() {
        assertEquals(0, Attempt.check(original, original, issues).caught.size)
        assertEquals(0, Attempt.check(original, "  ", issues).caught.size)
    }

    @Test fun deletionOnlyIssueNeedsTheWrongPartGone() {
        val i = Issue("discuss about", "discuss", "extra-word", Severity.MAJOR, "")
        assertEquals(1, Attempt.check("we need to discuss about it", "We need to discuss it", listOf(i)).caught.size)
        assertEquals(0, Attempt.check("we need to discuss about it", "We need to discuss about it.", listOf(i)).caught.size)
    }

    @Test fun wholeWordAndCaseSensitive() {
        assertTrue(Attempt.contains("I will go", "I"))
        assertFalse(Attempt.contains("It will go", "I"))
        assertFalse(Attempt.contains("i will go", "I"))
        assertTrue(Attempt.contains("the deck?", "?"))
    }
}
