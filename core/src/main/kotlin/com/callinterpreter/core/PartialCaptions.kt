package com.callinterpreter.core

data class PartialCaption(val revision:Long,val text:String)
/** Each stream owns a separate revision. A final or a discontinuity invalidates every older partial. */
class PartialCaptions {
    private var revision=0L
    private var current=""
    @Synchronized fun offer(text:String):PartialCaption?{
        val value=text.trim().take(1000)
        if(value==current)return null
        current=value;revision++
        return PartialCaption(revision,value)
    }
    @Synchronized fun invalidate(){revision++;current=""}
    @Synchronized fun accepts(candidate:PartialCaption)=candidate.revision==revision&&candidate.text==current
}
