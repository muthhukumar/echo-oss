package com.muthukumar.echo.engine

/**
 * Keyboard layouts as plain data. Geometry is in key units: a row is 10 units wide and every row
 * is 1 unit tall. The keyboard view scales units to pixels; the gesture decoder and autocorrect use
 * the same geometry, so what you see is what the decoder measures.
 */
enum class KeyType { CHAR, SHIFT, BACKSPACE, SYMBOLS, SYMBOLS_MORE, ALPHA, SPACE, ACTION, EMOJI }

data class Key(
    val type: KeyType,
    /** Text the key types (for CHAR keys), e.g. "a", ".com", "@". */
    val text: String = "",
    /** What is drawn; defaults to [text]. */
    val label: String = text,
    /** Small hint drawn in the corner; it is also the first long-press alternate. */
    val hint: String? = null,
    /** Long-press alternates, in popup order. */
    val alternates: List<String> = emptyList(),
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float = 1f,
) {
    val cx: Float get() = x + w / 2f
    val cy: Float get() = y + h / 2f
    val isLetter: Boolean get() = type == KeyType.CHAR && text.length == 1 && text[0].isLetter()
    fun contains(px: Float, py: Float) = px >= x && px < x + w && py >= y && py < y + h
}

enum class LayoutId { QWERTY, SYMBOLS, SYMBOLS_MORE, NUMBER, PHONE }

/** What kind of field the keyboard is typing into; decides the bottom row and the layout. */
enum class FieldKind { TEXT, EMAIL, URL, NUMBER, PHONE, DATETIME }

class KeyboardLayout(val id: LayoutId, val rowCount: Int, val keys: List<Key>) {
    val width: Float get() = 10f

    /** The key under (x, y), or the nearest key when the point is in a gap. */
    fun keyAt(x: Float, y: Float): Key? {
        keys.firstOrNull { it.contains(x, y) }?.let { return it }
        return keys.minByOrNull { d2(it, x, y) }
    }

    fun letterKey(c: Char): Key? = keys.firstOrNull { it.isLetter && it.text[0] == c.lowercaseChar() }

    private fun d2(k: Key, x: Float, y: Float): Float {
        val dx = x - k.cx
        val dy = y - k.cy
        return dx * dx + dy * dy
    }
}

object Layouts {
    private val ACCENTS = mapOf(
        'a' to "à á â ä æ ã å ā", 'c' to "ç ć č", 'e' to "è é ê ë ē ę ė", 'i' to "î ï í ī į ì",
        'n' to "ñ ń", 'o' to "ô ö ò ó œ ø ō õ", 's' to "ß ś š", 'u' to "û ü ù ú ū", 'y' to "ÿ", 'z' to "ž ź ż",
    )
    private const val ROW1 = "qwertyuiop"
    private const val ROW2 = "asdfghjkl"
    private const val ROW3 = "zxcvbnm"
    private const val DIGITS = "1234567890"

    /** Punctuation offered when holding the period key. */
    val PERIOD_ALTERNATES = listOf(",", "?", "!", "'", "\"", "-", ":", ";", "@", "/", "(", ")", "&", "…")

    fun qwerty(field: FieldKind = FieldKind.TEXT, numberRow: Boolean = false): KeyboardLayout {
        val keys = ArrayList<Key>()
        var y = 0f
        if (numberRow) {
            DIGITS.forEachIndexed { i, c -> keys += Key(KeyType.CHAR, "$c", x = i.toFloat(), y = y, w = 1f) }
            y += 1f
        }
        ROW1.forEachIndexed { i, c ->
            val hint = if (numberRow) null else DIGITS[i].toString()
            keys += letter(c, hint, i.toFloat(), y)
        }
        y += 1f
        ROW2.forEachIndexed { i, c -> keys += letter(c, null, 0.5f + i, y) }
        y += 1f
        keys += Key(KeyType.SHIFT, x = 0f, y = y, w = 1.5f)
        ROW3.forEachIndexed { i, c -> keys += letter(c, null, 1.5f + i, y) }
        keys += Key(KeyType.BACKSPACE, x = 8.5f, y = y, w = 1.5f)
        y += 1f
        keys += bottomRow(field, y, KeyType.SYMBOLS, "?123")
        return KeyboardLayout(LayoutId.QWERTY, y.toInt() + 1, keys)
    }

    fun symbols(field: FieldKind = FieldKind.TEXT): KeyboardLayout {
        val keys = ArrayList<Key>()
        DIGITS.forEachIndexed { i, c -> keys += Key(KeyType.CHAR, "$c", x = i.toFloat(), y = 0f, w = 1f, alternates = digitAlternates(c)) }
        "@#\$_&-+()/".forEachIndexed { i, c -> keys += Key(KeyType.CHAR, "$c", x = i.toFloat(), y = 1f, w = 1f, alternates = symbolAlternates(c)) }
        keys += Key(KeyType.SYMBOLS_MORE, label = "=\\<", x = 0f, y = 2f, w = 1.5f)
        "*\"':;!?".forEachIndexed { i, c -> keys += Key(KeyType.CHAR, "$c", x = 1.5f + i, y = 2f, w = 1f, alternates = symbolAlternates(c)) }
        keys += Key(KeyType.BACKSPACE, x = 8.5f, y = 2f, w = 1.5f)
        keys += bottomRow(field, 3f, KeyType.ALPHA, "ABC")
        return KeyboardLayout(LayoutId.SYMBOLS, 4, keys)
    }

    fun symbolsMore(field: FieldKind = FieldKind.TEXT): KeyboardLayout {
        val keys = ArrayList<Key>()
        listOf("~", "`", "|", "•", "√", "π", "÷", "×", "¶", "∆").forEachIndexed { i, s -> keys += Key(KeyType.CHAR, s, x = i.toFloat(), y = 0f, w = 1f) }
        listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\").forEachIndexed { i, s -> keys += Key(KeyType.CHAR, s, x = i.toFloat(), y = 1f, w = 1f) }
        keys += Key(KeyType.SYMBOLS, label = "?123", x = 0f, y = 2f, w = 1.5f)
        listOf("%", "©", "®", "™", "✓", "[", "]").forEachIndexed { i, s -> keys += Key(KeyType.CHAR, s, x = 1.5f + i, y = 2f, w = 1f) }
        keys += Key(KeyType.BACKSPACE, x = 8.5f, y = 2f, w = 1.5f)
        keys += bottomRow(field, 3f, KeyType.ALPHA, "ABC")
        return KeyboardLayout(LayoutId.SYMBOLS_MORE, 4, keys)
    }

    /** Numpad for number, decimal and date/time fields. */
    fun number(): KeyboardLayout {
        val keys = ArrayList<Key>()
        val grid = listOf(listOf("1", "2", "3", "-"), listOf("4", "5", "6", "␣"), listOf("7", "8", "9", "⌫"), listOf(",", "0", ".", "↵"))
        grid.forEachIndexed { r, row ->
            row.forEachIndexed { c, s ->
                val x = c * 2.5f
                keys += when (s) {
                    "␣" -> Key(KeyType.SPACE, x = x, y = r.toFloat(), w = 2.5f)
                    "⌫" -> Key(KeyType.BACKSPACE, x = x, y = r.toFloat(), w = 2.5f)
                    "↵" -> Key(KeyType.ACTION, x = x, y = r.toFloat(), w = 2.5f)
                    else -> Key(KeyType.CHAR, s, x = x, y = r.toFloat(), w = 2.5f)
                }
            }
        }
        return KeyboardLayout(LayoutId.NUMBER, 4, keys)
    }

    fun phone(): KeyboardLayout {
        val keys = ArrayList<Key>()
        val grid = listOf(listOf("1", "2", "3", "+"), listOf("4", "5", "6", "␣"), listOf("7", "8", "9", "⌫"), listOf("*", "0", "#", "↵"))
        grid.forEachIndexed { r, row ->
            row.forEachIndexed { c, s ->
                val x = c * 2.5f
                keys += when (s) {
                    "␣" -> Key(KeyType.SPACE, x = x, y = r.toFloat(), w = 2.5f)
                    "⌫" -> Key(KeyType.BACKSPACE, x = x, y = r.toFloat(), w = 2.5f)
                    "↵" -> Key(KeyType.ACTION, x = x, y = r.toFloat(), w = 2.5f)
                    "+" -> Key(KeyType.CHAR, "+", x = x, y = r.toFloat(), w = 2.5f, alternates = listOf("(", ")", "-", ".", ",", "/", "N", "P", "W", ";"))
                    else -> Key(KeyType.CHAR, s, x = x, y = r.toFloat(), w = 2.5f)
                }
            }
        }
        return KeyboardLayout(LayoutId.PHONE, 4, keys)
    }

    fun forField(field: FieldKind, numberRow: Boolean): KeyboardLayout = when (field) {
        FieldKind.NUMBER, FieldKind.DATETIME -> number()
        FieldKind.PHONE -> phone()
        else -> qwerty(field, numberRow)
    }

    private fun letter(c: Char, hint: String?, x: Float, y: Float): Key {
        val alts = buildList {
            if (hint != null) add(hint)
            ACCENTS[c]?.split(' ')?.let { addAll(it) }
        }
        return Key(KeyType.CHAR, "$c", hint = hint, alternates = alts, x = x, y = y, w = 1f)
    }

    private fun bottomRow(field: FieldKind, y: Float, modeType: KeyType, modeLabel: String): List<Key> {
        val mode = Key(modeType, label = modeLabel, x = 0f, y = y, w = 1.5f)
        val action = Key(KeyType.ACTION, x = 8.5f, y = y, w = 1.5f)
        val period = Key(KeyType.CHAR, ".", x = 7.5f, y = y, w = 1f, alternates = PERIOD_ALTERNATES)
        return when (field) {
            FieldKind.EMAIL -> listOf(
                mode, Key(KeyType.CHAR, "@", x = 1.5f, y = y, w = 1f),
                Key(KeyType.SPACE, x = 2.5f, y = y, w = 3.5f),
                Key(KeyType.CHAR, ".com", x = 6f, y = y, w = 1.5f, alternates = listOf(".in", ".org", ".net", ".co", ".io")),
                period, action,
            )
            FieldKind.URL -> listOf(
                mode, Key(KeyType.CHAR, "/", x = 1.5f, y = y, w = 1f),
                Key(KeyType.SPACE, x = 2.5f, y = y, w = 3.5f),
                Key(KeyType.CHAR, ".com", x = 6f, y = y, w = 1.5f, alternates = listOf(".in", ".org", ".net", ".co", ".io")),
                period, action,
            )
            else -> listOf(
                mode, Key(KeyType.CHAR, ",", x = 1.5f, y = y, w = 1f, alternates = listOf("emoji")),
                Key(KeyType.SPACE, x = 2.5f, y = y, w = 5f),
                period, action,
            )
        }
    }

    private fun digitAlternates(c: Char): List<String> = when (c) {
        '1' -> listOf("¹", "½", "⅓", "¼", "⅛"); '2' -> listOf("²", "⅔"); '3' -> listOf("³", "¾", "⅜")
        '4' -> listOf("⁴"); '5' -> listOf("⅝"); '7' -> listOf("⅞"); '0' -> listOf("ⁿ", "∅")
        else -> emptyList()
    }

    private fun symbolAlternates(c: Char): List<String> = when (c) {
        '$' -> listOf("₹", "€", "£", "¢", "¥", "₩"); '-' -> listOf("_", "–", "—", "·"); '+' -> listOf("±")
        '(' -> listOf("<", "{", "["); ')' -> listOf(">", "}", "]"); '*' -> listOf("†", "‡", "★")
        '"' -> listOf("“", "”", "„", "«", "»"); '\'' -> listOf("‘", "’", "‚", "‹", "›"); '!' -> listOf("¡")
        '?' -> listOf("¿"); '&' -> listOf("§"); '#' -> listOf("№"); '_' -> listOf("—")
        else -> emptyList()
    }

    /** Letters within ~1.3 key widths of each other on QWERTY, for fat-finger substitution costs. */
    val proximity: Map<Char, Set<Char>> by lazy {
        val letters = qwerty().keys.filter { it.isLetter }
        letters.associate { a ->
            a.text[0] to letters.filter { b ->
                b !== a && (a.cx - b.cx).let { it * it } + (a.cy - b.cy).let { it * it } <= 1.3f * 1.3f
            }.map { it.text[0] }.toSet()
        }
    }
}
