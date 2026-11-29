package com.callinterpreter.core

internal const val NATIVE_CAPTION_MAX_AGE_MS = 15_000L

/** The original text and its lifetime travel with the translation result. */
@ConsistentCopyVisibility
data class NativeCaptionSample private constructor(
    val text: String,
    val revision: Long,
    private val epoch: Long,
    private val generation: Long,
    private val observedAt: Long
) {
    fun canDisplayIn(state: NativeCaptionState, now: Long): Boolean =
        state.phase == 2 && state.epoch == epoch && state.captionGeneration == generation &&
            state.caption.isNotEmpty() && revision <= state.revision &&
            now < state.expires && now - observedAt in 0 until NATIVE_CAPTION_MAX_AGE_MS

    companion object {
        fun from(state: NativeCaptionState): NativeCaptionSample? {
            if (state.phase != 2 || state.caption.isEmpty()) return null
            return NativeCaptionSample(
                state.caption, state.revision, state.epoch, state.captionGeneration, state.observedAt
            )
        }
    }
}
