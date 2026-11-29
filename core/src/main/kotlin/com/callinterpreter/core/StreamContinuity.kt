package com.callinterpreter.core

/** Frames carry a local monotonic sequence. No timestamps or audio content are persisted. */
data class AsrFrame<T>(val sequence:Long,val payload:T)
class StreamContinuity {
    private var previous:Long?=null
    var missing:Long=0;private set
    var resets:Long=0;private set
    fun observe(sequence:Long):Boolean{
        require(sequence>=0)
        val last=previous
        previous=sequence
        if(last==null)return false
        if(last==Long.MAX_VALUE||sequence<=last){resets++;return true}
        val gap=sequence-last-1
        if(gap==0L)return false
        missing=if(Long.MAX_VALUE-missing<gap)Long.MAX_VALUE else missing+gap
        resets++
        return true
    }
    fun reset(){previous=null}
}
object AudioLevel {
    /** RMS relative to full scale; useful for diagnostics, not calibrated sound pressure. */
    fun dbfs(samples:ShortArray):Int{
        if(samples.isEmpty())return -96
        var energy=0.0
        for(s in samples){val normalized=s/32768.0;energy+=normalized*normalized}
        val rms=kotlin.math.sqrt(energy/samples.size)
        return if(rms<=0.0)-96 else (20*kotlin.math.log10(rms)).toInt().coerceIn(-96,0)
    }
}
