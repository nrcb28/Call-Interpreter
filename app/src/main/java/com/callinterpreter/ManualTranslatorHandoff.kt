package com.callinterpreter

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.callinterpreter.core.Languages
import java.util.UUID

internal object ManualTranslatorHandoff {
    data class LanguagePair(val source: String, val target: String)

    private data class Pending(val id: String, val pair: LanguagePair, val expiresAt: Long)

    private const val TOKEN = "com.callinterpreter.MANUAL_TRANSLATOR_TOKEN"
    private const val LIFETIME_MS = 10_000L
    private var pending: Pending? = null

    fun intent(context: Context, source: String, target: String): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(OPEN_MANUAL_TRANSLATOR)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(TOKEN, offer(source, target))

    @Synchronized
    private fun offer(source: String, target: String): String? {
        pending = null
        if (source == target || Languages.all.none { it.tag == source } || Languages.all.none { it.tag == target }) {
            return null
        }
        val id = UUID.randomUUID().toString()
        pending = Pending(id, LanguagePair(source, target), SystemClock.elapsedRealtime() + LIFETIME_MS)
        return id
    }

    @Synchronized
    fun take(intent: Intent): LanguagePair? {
        if (intent.action != OPEN_MANUAL_TRANSLATOR) return null
        val id = runCatching { intent.getStringExtra(TOKEN).also { intent.removeExtra(TOKEN) } }
            .getOrNull() ?: return null
        val entry = pending ?: return null
        if (SystemClock.elapsedRealtime() >= entry.expiresAt) {
            pending = null
            return null
        }
        if (entry.id != id) return null
        pending = null
        return entry.pair
    }
}
