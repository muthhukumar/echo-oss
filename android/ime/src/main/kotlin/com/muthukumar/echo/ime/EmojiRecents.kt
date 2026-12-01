package com.muthukumar.echo.ime

import android.content.Context

/** The last 32 emoji you picked, most recent first. Local to the phone. */
object EmojiRecents {
    private const val PREFS = "emoji_recents"
    private const val KEY = "list"
    private const val MAX = 32

    fun get(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "")!!.split('\u0001').filter { it.isNotEmpty() }

    fun add(context: Context, emoji: String) {
        val next = (listOf(emoji) + get(context).filter { it != emoji }).take(MAX)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, next.joinToString("\u0001")).apply()
    }
}
