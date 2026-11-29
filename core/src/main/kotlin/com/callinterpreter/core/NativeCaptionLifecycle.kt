package com.callinterpreter.core

data class NativeCaptionState(
    val connected: Boolean = false,
    val phase: Int = 0,
    val epoch: Long = 0,
    val expires: Long = 0,
    val candidates: List<String> = emptyList(),
    val selected: String? = null,
    val caption: String = "",
    val observedAt: Long = 0,
    val revision: Long = 0,
    val status: String = "Inactivo"
)

/** Pure transitions with an injected monotonic clock. */
class NativeCaptionLifecycle(private val now: () -> Long) {
    private companion object {
        const val PROBE_MS = 90_000L
        const val SESSION_MS = 600_000L
        const val CAPTION_MS = 15_000L
        const val INCOMPATIBLE = "No compatible con traducción automática en este dispositivo. Usa el traductor manual."
    }

    var state = NativeCaptionState()
        private set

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
                state.revision == 0L -> INCOMPATIBLE
                else -> "Tiempo de sesión agotado."
            })
            return false
        }
        if (state.caption.isNotEmpty() && time - state.observedAt >= CAPTION_MS) {
            state = state.copy(caption = "", observedAt = 0, status = "Esperando nuevos subtítulos.")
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

    fun candidate(id: String) {
        if (active(1) && NativeCaptionPolicy.allowedId(id) && id !in state.candidates) {
            state = state.copy(candidates = state.candidates + id)
        }
    }

    fun arm(id: String) {
        if (!active(1) || id !in state.candidates) return
        state = state.copy(
            phase = 2, epoch = state.epoch + 1, expires = now() + SESSION_MS, selected = id,
            status = "Esperando texto autorizado de la vista seleccionada."
        )
    }

    fun accept(id: String, text: String) {
        if (!active(2) || id != state.selected) return
        val safe = NativeCaptionPolicy.clean(text) ?: return
        if (safe != state.caption) {
            state = state.copy(
                caption = safe, observedAt = now(), revision = state.revision + 1,
                status = "Texto recibido de la vista seleccionada."
            )
        }
    }

    fun mayPublish(epoch: Long, revision: Long) =
        active(2) && state.epoch == epoch && state.revision == revision && state.caption.isNotEmpty()

    fun stop(message: String = "Sesión detenida.") {
        state = NativeCaptionState(connected = state.connected, epoch = state.epoch + 1, status = message)
    }
}
