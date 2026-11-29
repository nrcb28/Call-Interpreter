package com.callinterpreter.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Bounded WAV decoder for PCM16, not a general audio parser. */
object SpeechFrames {
    const val MAX_SECONDS=20
    const val MAX_BYTES=4*1024*1024
    fun fromWav(wav:ByteArray):ByteArray {
        require(wav.size in 44..MAX_BYTES)
        val b=ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        fun tag(at:Int)=String(wav,at,4,Charsets.US_ASCII)
        require(tag(0)=="RIFF" && tag(8)=="WAVE")
        val end=b.getInt(4).toLong()+8
        require(end in 12L..wav.size.toLong())
        var pos=12
        var rate=0;var channels=0;var block=0;var dataStart=-1;var dataSize=0
        while(pos.toLong()+8<=end){
            val length=b.getInt(pos+4)
            require(length>=0 && pos.toLong()+8+length<=end)
            val start=pos+8
            when(tag(pos)){
                "fmt "->{
                    require(rate==0 && length>=16 && b.getShort(start).toInt()==1)
                    channels=b.getShort(start+2).toInt()
                    rate=b.getInt(start+4)
                    block=b.getShort(start+12).toInt()
                    require(channels in 1..2 && rate in 8000..48000 && block==channels*2 && b.getShort(start+14).toInt()==16)
                }
                "data"->{require(dataStart<0);dataStart=start;dataSize=length}
            }
            pos=(start.toLong()+length+(length and 1)).toInt()
        }
        require(rate>0 && dataStart>=0 && dataSize>0 && dataSize%block==0)
        val count=dataSize/block
        require(count<=rate*MAX_SECONDS)
        fun sample(i:Int):Double {
            val offset=dataStart+i.coerceIn(0,count-1)*block
            return if(channels==1)b.getShort(offset).toDouble() else
                (b.getShort(offset).toDouble()+b.getShort(offset+2).toDouble())/2.0
        }
        val n=(count.toLong()*16000/rate).toInt()
        require(n>0)
        val out=ByteBuffer.allocate(((n+319)/320)*640).order(ByteOrder.LITTLE_ENDIAN)
        for(i in 0 until n){
            val index=i.toDouble()*rate/16000
            val floor=index.toInt()
            val f=index-floor
            out.putShort((sample(floor)*(1-f)+sample(floor+1)*f).roundToInt().coerceIn(-30000,30000).toShort())
        }
        return out.array()
    }
}
/** Owned TX only; one bounded utterance. Cancellation wipes not-yet-consumed data. */
class SpeechBuffer {
    private var data:ByteArray?=null
    private var position=0
    @Synchronized fun replace(pcm:ByteArray){
        require(pcm.isNotEmpty() && pcm.size%640==0 && pcm.size<=SpeechFrames.MAX_SECONDS*32000+640)
        clear()
        data=pcm.copyOf();position=0
    }
    @Synchronized fun next():ByteArray? {
        val bytes=data?:return null
        val frame=bytes.copyOfRange(position,position+640)
        bytes.fill(0,position,position+640);position+=640
        if(position==bytes.size)clear()
        return frame
    }
    @Synchronized fun active()=data!=null
    @Synchronized fun clear(){data?.fill(0);data=null;position=0}
}
data class SpokenDraft(val session:String,val turn:Long?,val language:String,val text:String)
object SpokenReply {
    private val prefixes=mapOf("en" to "Synthesized voice message. ", "es" to "Mensaje de voz sintetizada. ", "fr" to "Message vocal synthétisé. ", "de" to "Synthetische Sprachnachricht. ", "it" to "Messaggio vocale sintetizzato. ", "pt" to "Mensagem de voz sintetizada. ", "zh-Hans" to "这是一条合成语音消息。", "ja" to "合成音声によるメッセージです。", "ko" to "합성 음성 메시지입니다. ")
    val supportedLanguages:Set<String> get()=prefixes.keys
    val privateLanguages=setOf("en","es","fr","zh-Hans","ja","ko")
    fun disclosedText(draft:SpokenDraft):String? {
        val text=draft.text.trim()
        if(text.isEmpty()||text.length>220||text.any{it.isISOControl()})return null
        return prefixes[draft.language]?.let{it+text}
    }
}
