package com.muthukumar.echo.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.muthukumar.echo.capture.AppPolicy
import com.muthukumar.echo.capture.CaptureMode
import com.muthukumar.echo.capture.CaptureRules
import com.muthukumar.echo.engine.AutocorrectStrength
import com.muthukumar.echo.engine.OpenerMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class OneHanded { OFF, LEFT, RIGHT }

/** Everything the keyboard and the app can be configured with. Defaults are the first-run values. */
data class KeyboardSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val materialYou: Boolean = false,
    val keyBorders: Boolean = true,
    val numberRow: Boolean = false,
    /** Keyboard height as a percentage of the default (80–130). */
    val heightPercent: Int = 100,
    val oneHanded: OneHanded = OneHanded.OFF,
    val keyPopup: Boolean = true,
    /** 0 turns haptics off. */
    val hapticStrength: Int = 40,
    /** 0 turns key sounds off. */
    val soundVolume: Int = 0,
    val autocorrect: AutocorrectStrength = AutocorrectStrength.MODEST,
    val autoCapitalize: Boolean = true,
    val doubleSpacePeriod: Boolean = true,
    val swipeTyping: Boolean = true,
    val swipeTrail: Boolean = true,
    val spaceCursor: Boolean = true,
    /** Suggestions in an empty field: what you usually type first in that app at this time of day. */
    val openers: OpenerMode = OpenerMode.WORD,
    /** Learning off everywhere, like an incognito tab. */
    val incognito: Boolean = false,
    /** Capture switch (toolbar, Quick Settings tile). Off means paused until resumed. */
    val captureEnabled: Boolean = true,
    /** A timed pause (1 hour, until tomorrow) ends at this time. */
    val capturePausedUntil: Long = 0L,
    /** Back up learned words and phrases to Firestore after sign-in. */
    val backupLexicon: Boolean = true,
    val captureMode: CaptureMode = CaptureMode.DENYLIST,
    /** Apps added to the denylist by hand. */
    val deniedApps: Set<String> = emptySet(),
    /** Apps on the default denylist (banking, UPI…) that the user allowed. */
    val undeniedApps: Set<String> = emptySet(),
    /** Apps to capture from in allowlist mode. */
    val allowedApps: Set<String> = emptySet(),
    /** Messages shorter than this many words are not saved. */
    val minWords: Int = CaptureRules.bundled.minWords,
    /** Messages with fewer English words than this (percent) stay on the phone. */
    val englishPercent: Int = (CaptureRules.bundled.englishRatio * 100).toInt(),
    /** When the capture rules above last changed; drives the `settings/app` sync. 0 = never. */
    val captureRulesChangedAt: Long = 0L,
    /** New cards started per day in Review (the spec's default is 10). */
    val newCardsPerDay: Int = 10,
    /** Daily reminder with the due count. Off until turned on (it needs the notification permission). */
    val reminderEnabled: Boolean = false,
    /** Reminder time, minutes after midnight (default 20:00). */
    val reminderMinutes: Int = 20 * 60,
) {
    fun captureActive(now: Long): Boolean = captureEnabled && now >= capturePausedUntil

    fun appPolicy(ownPackages: Set<String>) = AppPolicy(captureMode, deniedApps, undeniedApps, allowedApps, ownPackages)

    /** The part of the settings that is synced to `settings/app`. */
    fun captureRulesKey() = listOf(captureMode, deniedApps, undeniedApps, allowedApps, minWords, englishPercent)
}

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext private val context: Context) {

    val settings: Flow<KeyboardSettings> = context.dataStore.data.map { it.toSettings() }

    suspend fun update(transform: (KeyboardSettings) -> KeyboardSettings) {
        context.dataStore.edit { prefs ->
            val prev = prefs.toSettings()
            var next = transform(prev)
            if (next.captureRulesKey() != prev.captureRulesKey() && next.captureRulesChangedAt == prev.captureRulesChangedAt) {
                next = next.copy(captureRulesChangedAt = System.currentTimeMillis())
            }
            prefs[THEME] = next.theme.name
            prefs[MATERIAL_YOU] = next.materialYou
            prefs[KEY_BORDERS] = next.keyBorders
            prefs[NUMBER_ROW] = next.numberRow
            prefs[HEIGHT] = next.heightPercent.coerceIn(80, 130)
            prefs[ONE_HANDED] = next.oneHanded.name
            prefs[KEY_POPUP] = next.keyPopup
            prefs[HAPTIC] = next.hapticStrength.coerceIn(0, 100)
            prefs[SOUND] = next.soundVolume.coerceIn(0, 100)
            prefs[AUTOCORRECT] = next.autocorrect.name
            prefs[AUTO_CAPS] = next.autoCapitalize
            prefs[DOUBLE_SPACE] = next.doubleSpacePeriod
            prefs[SWIPE] = next.swipeTyping
            prefs[SWIPE_TRAIL] = next.swipeTrail
            prefs[SPACE_CURSOR] = next.spaceCursor
            prefs[OPENERS] = next.openers.name
            prefs[INCOGNITO] = next.incognito
            prefs[CAPTURE] = next.captureEnabled
            prefs[CAPTURE_PAUSED_UNTIL] = next.capturePausedUntil
            prefs[BACKUP] = next.backupLexicon
            prefs[CAPTURE_MODE] = next.captureMode.name
            prefs[DENIED] = next.deniedApps
            prefs[UNDENIED] = next.undeniedApps
            prefs[ALLOWED] = next.allowedApps
            prefs[MIN_WORDS] = next.minWords.coerceIn(1, 20)
            prefs[ENGLISH_PERCENT] = next.englishPercent.coerceIn(0, 100)
            prefs[RULES_CHANGED_AT] = next.captureRulesChangedAt
            prefs[NEW_CARDS] = next.newCardsPerDay.coerceIn(0, 50)
            prefs[REMINDER] = next.reminderEnabled
            prefs[REMINDER_MINUTES] = next.reminderMinutes.coerceIn(0, 24 * 60 - 1)
        }
    }

    private fun Preferences.toSettings(): KeyboardSettings {
        val d = KeyboardSettings()
        return KeyboardSettings(
            theme = enumOr(this[THEME], d.theme),
            materialYou = this[MATERIAL_YOU] ?: d.materialYou,
            keyBorders = this[KEY_BORDERS] ?: d.keyBorders,
            numberRow = this[NUMBER_ROW] ?: d.numberRow,
            heightPercent = this[HEIGHT] ?: d.heightPercent,
            oneHanded = enumOr(this[ONE_HANDED], d.oneHanded),
            keyPopup = this[KEY_POPUP] ?: d.keyPopup,
            hapticStrength = this[HAPTIC] ?: d.hapticStrength,
            soundVolume = this[SOUND] ?: d.soundVolume,
            autocorrect = enumOr(this[AUTOCORRECT], d.autocorrect),
            autoCapitalize = this[AUTO_CAPS] ?: d.autoCapitalize,
            doubleSpacePeriod = this[DOUBLE_SPACE] ?: d.doubleSpacePeriod,
            swipeTyping = this[SWIPE] ?: d.swipeTyping,
            swipeTrail = this[SWIPE_TRAIL] ?: d.swipeTrail,
            spaceCursor = this[SPACE_CURSOR] ?: d.spaceCursor,
            openers = enumOr(this[OPENERS], d.openers),
            incognito = this[INCOGNITO] ?: d.incognito,
            captureEnabled = this[CAPTURE] ?: d.captureEnabled,
            capturePausedUntil = this[CAPTURE_PAUSED_UNTIL] ?: d.capturePausedUntil,
            backupLexicon = this[BACKUP] ?: d.backupLexicon,
            captureMode = enumOr(this[CAPTURE_MODE], d.captureMode),
            deniedApps = this[DENIED] ?: d.deniedApps,
            undeniedApps = this[UNDENIED] ?: d.undeniedApps,
            allowedApps = this[ALLOWED] ?: d.allowedApps,
            minWords = this[MIN_WORDS] ?: d.minWords,
            englishPercent = this[ENGLISH_PERCENT] ?: d.englishPercent,
            captureRulesChangedAt = this[RULES_CHANGED_AT] ?: d.captureRulesChangedAt,
            newCardsPerDay = this[NEW_CARDS] ?: d.newCardsPerDay,
            reminderEnabled = this[REMINDER] ?: d.reminderEnabled,
            reminderMinutes = this[REMINDER_MINUTES] ?: d.reminderMinutes,
        )
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default

    private companion object {
        val Context.dataStore: DataStore<Preferences> by preferencesDataStore("keyboard_settings")
        val THEME = stringPreferencesKey("theme")
        val MATERIAL_YOU = booleanPreferencesKey("material_you")
        val KEY_BORDERS = booleanPreferencesKey("key_borders")
        val NUMBER_ROW = booleanPreferencesKey("number_row")
        val HEIGHT = intPreferencesKey("height_percent")
        val ONE_HANDED = stringPreferencesKey("one_handed")
        val KEY_POPUP = booleanPreferencesKey("key_popup")
        val HAPTIC = intPreferencesKey("haptic_strength")
        val SOUND = intPreferencesKey("sound_volume")
        val AUTOCORRECT = stringPreferencesKey("autocorrect")
        val AUTO_CAPS = booleanPreferencesKey("auto_caps")
        val DOUBLE_SPACE = booleanPreferencesKey("double_space_period")
        val SWIPE = booleanPreferencesKey("swipe_typing")
        val SWIPE_TRAIL = booleanPreferencesKey("swipe_trail")
        val SPACE_CURSOR = booleanPreferencesKey("space_cursor")
        val OPENERS = stringPreferencesKey("openers")
        val INCOGNITO = booleanPreferencesKey("incognito")
        val CAPTURE = booleanPreferencesKey("capture_enabled")
        val CAPTURE_PAUSED_UNTIL = longPreferencesKey("capture_paused_until")
        val BACKUP = booleanPreferencesKey("backup_lexicon")
        val CAPTURE_MODE = stringPreferencesKey("capture_mode")
        val DENIED = stringSetPreferencesKey("denied_apps")
        val UNDENIED = stringSetPreferencesKey("undenied_apps")
        val ALLOWED = stringSetPreferencesKey("allowed_apps")
        val MIN_WORDS = intPreferencesKey("min_words")
        val ENGLISH_PERCENT = intPreferencesKey("english_percent")
        val RULES_CHANGED_AT = longPreferencesKey("capture_rules_changed_at")
        val NEW_CARDS = intPreferencesKey("new_cards_per_day")
        val REMINDER = booleanPreferencesKey("reminder_enabled")
        val REMINDER_MINUTES = intPreferencesKey("reminder_minutes")
    }
}
