package com.muthukumar.echo.data.clipboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import com.muthukumar.echo.data.AppScope
import com.muthukumar.echo.data.db.ClipEntity
import com.muthukumar.echo.data.db.EchoDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Clipboard history for the keyboard's clipboard panel.
 *
 * - Recent items; pinned ones stay, unpinned ones expire after [TTL_MS] (one hour).
 * - Anything Android marks as sensitive (`ClipDescription.EXTRA_IS_SENSITIVE`, set by password
 *   managers and banking apps) is never stored.
 *
 * Android only lets the active keyboard read the clipboard, so the keyboard service calls
 * [start]/[stop] while it is alive.
 */
@Singleton
class ClipboardHistory @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: EchoDatabase,
    @AppScope private val scope: CoroutineScope,
) {
    private val cm = context.getSystemService(ClipboardManager::class.java)
    private val listener = ClipboardManager.OnPrimaryClipChangedListener { capture() }

    @OptIn(ExperimentalCoroutinesApi::class)
    val items: Flow<List<ClipEntity>> = flow {
        while (true) { emit(System.currentTimeMillis() - TTL_MS); delay(60_000) }
    }.flatMapLatest { since -> db.clips().recent(since) }

    fun start() {
        cm.addPrimaryClipChangedListener(listener)
        scope.launch { db.clips().deleteExpired(System.currentTimeMillis() - TTL_MS) }
    }

    fun stop() = cm.removePrimaryClipChangedListener(listener)

    private fun capture() {
        val clip = try { cm.primaryClip } catch (_: SecurityException) { null } ?: return
        val description = clip.description
        if (isSensitive(description)) return
        val text = (0 until clip.itemCount).firstNotNullOfOrNull { clip.getItemAt(it).text?.toString() }
            ?.takeIf { it.isNotBlank() && it.length <= MAX_LEN } ?: return
        scope.launch {
            val existing = db.clips().find(text)
            db.clips().upsert(existing?.copy(createdAt = System.currentTimeMillis()) ?: ClipEntity(text = text, createdAt = System.currentTimeMillis()))
        }
    }

    fun setPinned(id: Long, pinned: Boolean) = scope.launch { db.clips().setPinned(id, pinned) }
    fun delete(id: Long) = scope.launch { db.clips().delete(id) }
    fun clearUnpinned() = scope.launch { db.clips().clearUnpinned() }

    companion object {
        const val TTL_MS = 60 * 60 * 1000L
        const val MAX_LEN = 5_000

        fun isSensitive(description: ClipDescription?): Boolean {
            val extras: PersistableBundle = description?.extras ?: return false
            val key = if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE"
            return extras.getBoolean(key, false) || extras.getBoolean("android.content.extra.IS_SENSITIVE", false)
        }
    }
}
