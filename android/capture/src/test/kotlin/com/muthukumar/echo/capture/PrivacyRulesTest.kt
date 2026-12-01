package com.muthukumar.echo.capture

import com.muthukumar.echo.engine.FieldInfo
import com.muthukumar.echo.engine.FieldInfo.Companion.IME_ACTION_SEND
import com.muthukumar.echo.engine.FieldInfo.Companion.IME_FLAG_NO_PERSONALIZED_LEARNING
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_CLASS_DATETIME
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_CLASS_NUMBER
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_CLASS_PHONE
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_CLASS_TEXT
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_NUMBER_VARIATION_PASSWORD
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_FLAG_MULTI_LINE
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_VARIATION_FILTER
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_VARIATION_PASSWORD
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_VARIATION_URI
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_VARIATION_WEB_PASSWORD
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyRulesTest {
    private val chat = TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_MULTI_LINE
    private val policy = AppPolicy(ownPackages = setOf("com.muthukumar.echo"))

    private fun may(inputType: Int, pkg: String = "com.whatsapp", ime: Int = IME_ACTION_SEND, on: Boolean = true, incognito: Boolean = false, p: AppPolicy = policy) =
        PrivacyRules.mayCapture(FieldInfo(inputType, ime, pkg), p, on, incognito)

    @Test fun ordinaryChatFieldIsCaptured() = assertTrue(may(chat))

    @Test fun passwordFieldsAreNeverCaptured() {
        for (v in listOf(TYPE_TEXT_VARIATION_PASSWORD, TYPE_TEXT_VARIATION_WEB_PASSWORD, TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)) {
            assertFalse("text variation $v", may(TYPE_CLASS_TEXT or v))
        }
        assertFalse(may(TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD))
    }

    @Test fun numberPhoneDateEmailUrlAndFilterFieldsAreNeverCaptured() {
        for (t in listOf(TYPE_CLASS_NUMBER, TYPE_CLASS_PHONE, TYPE_CLASS_DATETIME,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_URI,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_FILTER)) {
            assertFalse("inputType $t", may(t))
        }
    }

    @Test fun noPersonalizedLearningIsNeverCaptured() =
        assertFalse(may(chat, ime = IME_ACTION_SEND or IME_FLAG_NO_PERSONALIZED_LEARNING))

    @Test fun pausedOrIncognitoIsNeverCaptured() {
        assertFalse(may(chat, on = false))
        assertFalse(may(chat, incognito = true))
    }

    @Test fun bankingAndPasswordManagerAppsAreDeniedByDefault() {
        for (pkg in listOf("com.google.android.apps.nbu.paisa.user", "net.one97.paytm", "com.phonepe.app",
            "com.csam.icici.bank.imobile", "com.sbi.lotusintouch", "com.x8bit.bitwarden",
            "com.google.android.apps.authenticator2", "com.example.mybank", "in.someone.upi", "com.acme.wallet")) {
            assertFalse(pkg, may(chat, pkg = pkg))
        }
        // Keyword matching doesn't catch ordinary apps.
        for (pkg in listOf("com.whatsapp", "com.Slack", "com.google.android.gm", "com.cupid.dating", "com.spotify.music")) {
            assertTrue(pkg, may(chat, pkg = pkg))
        }
    }

    @Test fun ownAppIsNeverCaptured() = assertFalse(may(chat, pkg = "com.muthukumar.echo"))

    @Test fun denylistEdits() {
        val p = policy.copy(denied = setOf("com.whatsapp"), undenied = setOf("com.phonepe.app"))
        assertFalse(may(chat, pkg = "com.whatsapp", p = p))
        assertTrue(may(chat, pkg = "com.phonepe.app", p = p))
    }

    @Test fun allowlistModeCapturesOnlyChosenApps() {
        val p = policy.copy(mode = CaptureMode.ALLOWLIST, allowed = setOf("com.Slack", "net.one97.paytm"))
        assertTrue(may(chat, pkg = "com.Slack", p = p))
        assertFalse(may(chat, pkg = "com.whatsapp", p = p))
        // A default-denied app stays denied even when allowlisted, unless taken off the denylist.
        assertFalse(may(chat, pkg = "net.one97.paytm", p = p))
    }
}
