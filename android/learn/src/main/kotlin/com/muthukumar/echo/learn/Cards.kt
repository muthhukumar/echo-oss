package com.muthukumar.echo.learn

/** Card ids and contents the app creates. The MCP server creates sentence and spelling cards. */
object Cards {
    fun phraseCardId(phraseId: String) = "phrase-$phraseId"
    fun sentenceCardId(entryId: String) = "sentence-$entryId"

    /** A phrase card asks for the natural phrase, given the sentence it came from (or my note). */
    fun phraseCard(phrase: Phrase, entry: Entry?, now: Long) = Card(
        id = phraseCardId(phrase.id),
        type = CardType.PHRASE,
        entryId = phrase.fromEntryId,
        front = entry?.text ?: phrase.note.ifBlank { phrase.text },
        back = phrase.text,
        tags = entry?.correction?.tags.orEmpty(),
        srs = Srs(due = now),
        createdAt = now,
    )

    /** What the Review screen asks for each card type. */
    fun prompt(type: CardType) = when (type) {
        CardType.SENTENCE -> "Your fix"
        CardType.SPELLING -> "Spell it correctly"
        CardType.PHRASE -> "Say it naturally"
        CardType.DRILL -> "Your answer"
    }
}
