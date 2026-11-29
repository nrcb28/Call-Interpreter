package com.callinterpreter.core

import java.security.MessageDigest

data class NativeCaptionCandidate(val windowId: Int, val viewId: String)

data class NativeCaptionState(
    val connected: Boolean = false,
    val phase: Int = 0,
    val epoch: Long = 0,
    val expires: Long = 0,
    val candidates: List<NativeCaptionCandidate> = emptyList(),
    val selected: NativeCaptionCandidate? = null,
    val caption: String = "",
    val captionGeneration: Long = 0,
    val observedAt: Long = 0,
    val revision: Long = 0,
    val status: String = "Inactivo"
)

/** Pure transitions with an injected monotonic clock. */
class NativeCaptionLifecycle(private val now: () -> Long) {
    private companion object {
        const val PROBE_MS = 90_000L
        const val FIRST_CAPTION_MS = 30_000L
        const val SESSION_MS = 600_000L
        const val MAX_CANDIDATES = 12
    }

    var state = NativeCaptionState()
        private set
    private var sessionDeadline = 0L
    private var expiredCaptionDigest: ByteArray? = null

    fun connected(value: Boolean) {
        if (!value) stop("Servicio desconectado.")
        state = state.copy(connected = value)
    }

    fun valid(inCall: Boolean, locked: Boolean): Boolean {
        if (state.phase == 0) return false
        if (!state.connected || !inCall || locked) {
            stop("Llamada finalizada o dispositivo bloqueado.")
            return false
        }
        return refresh()
    }

    private fun refresh(): Boolean {
        val time = now()
        if (time >= state.expires) {
            stop(when {
                state.phase == 1 && state.candidates.isNotEmpty() -> "Búsqueda agotada sin confirmar una vista."
                state.phase == 1 -> "No se detectó una vista compatible en esta prueba. Puedes usar el traductor manual."
                state.revision == 0L -> "La vista seleccionada no entregó texto durante la prueba. Puedes usar el traductor manual."
                else -> "Tiempo de sesión agotado."
            })
            return false
        }
        if (state.caption.isNotEmpty() && time - state.observedAt >= NATIVE_CAPTION_MAX_AGE_MS) {
            // A later event can still report the same stale node text. Keep only its digest.
            expiredCaptionDigest = captionDigest(state.caption)
            clearCaption()
        }
        return true
    }

    private fun active(phase: Int) = state.phase == phase && state.connected && refresh()

    fun probe() {
        if (!state.connected || state.phase != 0) return
        state = NativeCaptionState(
            connected = true, phase = 1, epoch = state.epoch + 1, expires = now() + PROBE_MS,
            status = "Buscando identificadores de subtítulos durante la llamada."
        )
    }

    fun candidate(candidate: NativeCaptionCandidate) {
        if (active(1) && NativeCaptionPolicy.validWindow(candidate.windowId) &&
            state.candidates.size < MAX_CANDIDATES &&
            NativeCaptionPolicy.allowedId(candidate.viewId) && candidate !in state.candidates) {
            state = state.copy(candidates = state.candidates + candidate)
        }
    }

    fun arm(candidate: NativeCaptionCandidate) {
        if (!active(1) || candidate !in state.candidates) return
        val startedAt = now()
        sessionDeadline = startedAt + SESSION_MS
        state = state.copy(
            phase = 2, epoch = state.epoch + 1, expires = startedAt + FIRST_CAPTION_MS,
            selected = candidate, status = "Esperando el primer subtítulo autorizado durante un máximo de 30 segundos."
        )
    }

    fun accept(candidate: NativeCaptionCandidate, readText: () -> CharSequence?) {
        if (!active(2)) return
        val selected = state.selected ?: return
        if (candidate != selected) {
            if (candidate.viewId == selected.viewId) stop("Cambió la ventana de subtítulos. Vuelve a autorizarla.")
            return
        }
        val text = readText()
        if (text.isNullOrBlank()) {
            expiredCaptionDigest = null
            clearCaption()
            return
        }
        val safe = NativeCaptionPolicy.clean(text) ?: return
        if (safe == state.caption || expiredCaptionDigest?.contentEquals(captionDigest(safe)) == true) return
        expiredCaptionDigest = null
        state = state.copy(
            caption = safe, observedAt = now(), revision = state.revision + 1,
            expires = sessionDeadline, status = "Texto recibido de la vista seleccionada."
        )
    }

    private fun clearCaption() {
        if (state.caption.isEmpty()) return
        state = state.copy(
            caption = "", observedAt = 0, captionGeneration = state.captionGeneration + 1,
            status = "Esperando nuevos subtítulos."
        )
    }

    private fun captionDigest(text: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray())

    fun mayPublish(epoch: Long, revision: Long) =
        active(2) && state.epoch == epoch && state.revision == revision && state.caption.isNotEmpty()

    fun stop(message: String = "Sesión detenida.") {
        sessionDeadline = 0L
        expiredCaptionDigest = null
        state = NativeCaptionState(connected = state.connected, epoch = state.epoch + 1, status = message)
    }
}
