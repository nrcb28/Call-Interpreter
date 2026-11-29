package com.callinterpreter.core

/** 20 ms frames, bounded utterances, simple energy gate (not a trained VAD). */
class SpeechChunker(private val maxFrames:Int=300,private val trailingFrames:Int=30,
    private val minimumVoiced:Int=10,private val thresholdDbfs:Int=-43):AutoCloseable {
    init {require(maxFrames in 50..500 && trailingFrames in 5..maxFrames && minimumVoiced in 1..maxFrames)}
    private val buffer=ShortArray(maxFrames*320)
    private var count=0
    private var voiced=0
    private var silence=0
    fun accept(frame:ShortArray):FloatArray?{
        require(frame.size==320)
        val speaking=AudioLevel.dbfs(frame)>=thresholdDbfs
        if(count==0&&!speaking)return null
        frame.copyInto(buffer,count*320)
        count++
        if(speaking){voiced++;silence=0}else silence++
        if(count<maxFrames && silence<trailingFrames)return null
        val result=if(voiced>=minimumVoiced)FloatArray(count*320){buffer[it]/32768f}else null
        reset()
        return result
    }
    fun reset(){buffer.fill(0);count=0;voiced=0;silence=0}
    override fun close()=reset()
}
enum class AsrChoice { AUTO, VOSK, WHISPER }
object AsrSelection {
    fun choose(choice:AsrChoice,voskReady:Boolean,whisperReady:Boolean,quality:QualityTier):AsrChoice? {
        if(quality==QualityTier.STOP)return null
        val whisperAllowed=whisperReady&&quality==QualityTier.FULL
        return when(choice){
            AsrChoice.AUTO->if(voskReady)AsrChoice.VOSK else if(whisperAllowed)AsrChoice.WHISPER else null
            AsrChoice.VOSK->if(voskReady)choice else null
            AsrChoice.WHISPER->if(whisperAllowed)choice else null
        }
    }
}
