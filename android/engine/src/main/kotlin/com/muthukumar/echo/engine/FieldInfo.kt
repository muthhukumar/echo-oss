package com.muthukumar.echo.engine

/**
 * What the keyboard knows about the focused field, derived from Android's `EditorInfo.inputType`
 * and `imeOptions`. Constants mirror `android.text.InputType` and `android.view.inputmethod.EditorInfo`
 * (stable platform values), so these rules stay pure Kotlin and are unit-tested on the JVM.
 */
data class FieldInfo(val inputType: Int, val imeOptions: Int = 0, val packageName: String = "") {

    private val cls get() = inputType and TYPE_MASK_CLASS
    private val variation get() = inputType and TYPE_MASK_VARIATION

    val isPassword: Boolean
        get() = when (cls) {
            TYPE_CLASS_TEXT -> variation == TYPE_TEXT_VARIATION_PASSWORD ||
                variation == TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            TYPE_CLASS_NUMBER -> variation == TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }

    val kind: FieldKind
        get() = when (cls) {
            TYPE_CLASS_NUMBER -> FieldKind.NUMBER
            TYPE_CLASS_PHONE -> FieldKind.PHONE
            TYPE_CLASS_DATETIME -> FieldKind.DATETIME
            TYPE_CLASS_TEXT -> when (variation) {
                TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> FieldKind.EMAIL
                TYPE_TEXT_VARIATION_URI -> FieldKind.URL
                else -> FieldKind.TEXT
            }
            else -> FieldKind.TEXT
        }

    /** The app asked keyboards not to learn from this field (incognito tabs, private fields). */
    val noPersonalizedLearning: Boolean get() = (imeOptions and IME_FLAG_NO_PERSONALIZED_LEARNING) != 0

    /** Never learn from: passwords, number and phone fields, and fields that opt out. */
    val mayLearn: Boolean
        get() = !isPassword && !noPersonalizedLearning && cls == TYPE_CLASS_TEXT &&
            kind != FieldKind.EMAIL && kind != FieldKind.URL

    /**
     * Messages may be captured only from ordinary text fields: never passwords (any variation),
     * number, phone or date fields, email or URL fields, filters, or fields that opt out of learning.
     */
    val mayCapture: Boolean get() = mayLearn && variation != TYPE_TEXT_VARIATION_FILTER

    /**
     * Openers (what you type first in an empty field) are learned and offered in every text field
     * except passwords, including search boxes, fields that ask for no suggestions or no learning,
     * and every app: it's your own keyboard and the data stays on the phone.
     */
    val mayOpen: Boolean get() = cls == TYPE_CLASS_TEXT && !isPassword

    /** Suggestions and autocorrect only make sense in ordinary text. */
    val wantsSuggestions: Boolean
        get() = cls == TYPE_CLASS_TEXT && !isPassword && kind == FieldKind.TEXT &&
            (inputType and TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0 && variation != TYPE_TEXT_VARIATION_FILTER

    /** Like Gboard, autocorrect ordinary text even without TYPE_TEXT_FLAG_AUTO_CORRECT; never names. */
    val wantsAutoCorrect: Boolean
        get() = wantsSuggestions && variation != TYPE_TEXT_VARIATION_PERSON_NAME

    /** Gesture typing is offered only where words are typed. */
    val allowsGesture: Boolean get() = cls == TYPE_CLASS_TEXT && !isPassword && kind == FieldKind.TEXT

    /** The field asked for automatic capitals (sentences, words or all characters). */
    val wantsCaps: Boolean get() = cls == TYPE_CLASS_TEXT && !isPassword && (inputType and (0x1000 or 0x2000 or TYPE_TEXT_FLAG_CAP_SENTENCES)) != 0

    val isMultiLine: Boolean get() = (inputType and TYPE_TEXT_FLAG_MULTI_LINE) != 0

    val action: ImeAction
        get() {
            if ((imeOptions and IME_FLAG_NO_ENTER_ACTION) != 0) return ImeAction.ENTER
            return when (imeOptions and IME_MASK_ACTION) {
                IME_ACTION_GO -> ImeAction.GO
                IME_ACTION_SEARCH -> ImeAction.SEARCH
                IME_ACTION_SEND -> ImeAction.SEND
                IME_ACTION_NEXT -> ImeAction.NEXT
                IME_ACTION_DONE -> ImeAction.DONE
                IME_ACTION_PREVIOUS -> ImeAction.PREVIOUS
                else -> if (isMultiLine) ImeAction.ENTER else ImeAction.DONE
            }
        }

    /** The raw action id to pass to `performEditorAction`. */
    val actionId: Int get() = imeOptions and IME_MASK_ACTION

    companion object {
        const val TYPE_MASK_CLASS = 0x0000000f
        const val TYPE_MASK_VARIATION = 0x00000ff0
        const val TYPE_CLASS_TEXT = 1
        const val TYPE_CLASS_NUMBER = 2
        const val TYPE_CLASS_PHONE = 3
        const val TYPE_CLASS_DATETIME = 4
        const val TYPE_TEXT_VARIATION_NORMAL = 0x00
        const val TYPE_TEXT_VARIATION_URI = 0x10
        const val TYPE_TEXT_VARIATION_EMAIL_ADDRESS = 0x20
        const val TYPE_TEXT_VARIATION_PERSON_NAME = 0x60
        const val TYPE_TEXT_VARIATION_PASSWORD = 0x80
        const val TYPE_TEXT_VARIATION_VISIBLE_PASSWORD = 0x90
        const val TYPE_TEXT_VARIATION_WEB_EDIT_TEXT = 0xa0
        const val TYPE_TEXT_VARIATION_FILTER = 0xb0
        const val TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS = 0xd0
        const val TYPE_TEXT_VARIATION_WEB_PASSWORD = 0xe0
        const val TYPE_NUMBER_VARIATION_PASSWORD = 0x10
        const val TYPE_TEXT_FLAG_CAP_SENTENCES = 0x4000
        const val TYPE_TEXT_FLAG_AUTO_CORRECT = 0x8000
        const val TYPE_TEXT_FLAG_AUTO_COMPLETE = 0x10000
        const val TYPE_TEXT_FLAG_MULTI_LINE = 0x20000
        const val TYPE_TEXT_FLAG_NO_SUGGESTIONS = 0x80000

        const val IME_MASK_ACTION = 0x000000ff
        const val IME_ACTION_UNSPECIFIED = 0
        const val IME_ACTION_NONE = 1
        const val IME_ACTION_GO = 2
        const val IME_ACTION_SEARCH = 3
        const val IME_ACTION_SEND = 4
        const val IME_ACTION_NEXT = 5
        const val IME_ACTION_DONE = 6
        const val IME_ACTION_PREVIOUS = 7
        const val IME_FLAG_NO_PERSONALIZED_LEARNING = 0x1000000
        const val IME_FLAG_NO_ENTER_ACTION = 0x40000000
    }
}

enum class ImeAction { ENTER, GO, SEARCH, SEND, NEXT, DONE, PREVIOUS }
