package com.muthukumar.echo.engine

import com.muthukumar.echo.engine.FieldInfo.Companion.IME_ACTION_SEND
import com.muthukumar.echo.engine.FieldInfo.Companion.IME_FLAG_NO_PERSONALIZED_LEARNING
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_CLASS_NUMBER
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_CLASS_PHONE
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_CLASS_TEXT
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_NUMBER_VARIATION_PASSWORD
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_FLAG_CAP_SENTENCES
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_FLAG_MULTI_LINE
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_VARIATION_PASSWORD
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_VARIATION_URI
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_VARIATION_WEB_PASSWORD
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Privacy rules: hard requirements. */
class FieldInfoTest {
    private val passwords = listOf(
        TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD,
        TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_WEB_PASSWORD,
        TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD,
        TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD or TYPE_TEXT_FLAG_CAP_SENTENCES,
    )

    @Test fun `password fields are never learned, suggested or swiped`() {
        for (t in passwords) {
            val f = FieldInfo(t)
            assertTrue(Integer.toHexString(t), f.isPassword)
            assertFalse(f.mayLearn)
            assertFalse(f.wantsSuggestions)
            assertFalse(f.allowsGesture)
        }
    }

    @Test fun `number and phone fields are never learned`() {
        assertFalse(FieldInfo(TYPE_CLASS_NUMBER).mayLearn)
        assertFalse(FieldInfo(TYPE_CLASS_PHONE).mayLearn)
        assertEquals(FieldKind.NUMBER, FieldInfo(TYPE_CLASS_NUMBER).kind)
        assertEquals(FieldKind.PHONE, FieldInfo(TYPE_CLASS_PHONE).kind)
    }

    @Test fun `fields that opt out of learning are respected`() {
        val f = FieldInfo(TYPE_CLASS_TEXT, IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertFalse(f.mayLearn)
        assertTrue(f.wantsSuggestions)
    }

    @Test fun `ordinary text is learned`() {
        assertTrue(FieldInfo(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_CAP_SENTENCES).mayLearn)
    }

    @Test fun `email and url fields get their own keys`() {
        assertEquals(FieldKind.EMAIL, FieldInfo(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS).kind)
        assertEquals(FieldKind.URL, FieldInfo(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_URI).kind)
        val email = Layouts.forField(FieldKind.EMAIL, false).keys.map { it.text }
        assertTrue("@" in email && ".com" in email)
        val url = Layouts.forField(FieldKind.URL, false).keys.map { it.text }
        assertTrue("/" in url && ".com" in url)
    }

    @Test fun `action key follows the field`() {
        assertEquals(ImeAction.SEND, FieldInfo(TYPE_CLASS_TEXT, IME_ACTION_SEND).action)
        assertEquals(ImeAction.ENTER, FieldInfo(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_MULTI_LINE).action)
    }
}
