package com.callinterpreter.core

/** Restrictive candidate gate, NOT a claim that any of these view IDs exist on a device.
 * No global window searches, notification events, editable fields, or fallback packages.
 */
object NativeCaptionPolicy {
    const val PACKAGE = "com.google.android.as"
    private val names=setOf("caption_text","captions_text","live_caption_text","live_captions_text",
        "caption_transcript","live_caption_transcript","caption_line","caption_line_text","transcript_text")
    internal fun allowedId(id: String?) = id != null && id.startsWith(PACKAGE + ":id/") &&
        id.substringAfter(":id/") in names

    internal fun validWindow(id: Int) = id in 0 until Int.MAX_VALUE

    fun candidate(
        pkg: String?, id: String?, eventWindowId: Int, nodeWindowId: Int,
        textView: Boolean, visible: Boolean, editable: Boolean, password: Boolean, sensitive: Boolean
    ): NativeCaptionCandidate? {
        if (pkg != PACKAGE || id == null || !allowedId(id) || !validWindow(eventWindowId) ||
            eventWindowId != nodeWindowId || !textView || !visible || editable || password || sensitive) return null
        return NativeCaptionCandidate(nodeWindowId, id)
    }
    fun clean(value:CharSequence?):String? {
        if(value==null||value.length !in 1..1000)return null
        return value.toString().trim().takeIf{it.isNotBlank()&&it.none{c->c.isISOControl()&&c!='\n'&&c!='\t'}}
    }
}
