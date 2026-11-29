package com.callinterpreter.core

data class PcmFrame(val speaker:Speaker,val sequence:Long,val elapsedMs:Long,val pcm:ByteArray) {
    init { require(pcm.size==640 && sequence>=0 && elapsedMs>=0) }
}
data class FrameOffer(val dropped:Boolean,val queued:Int)
class BoundedPcmQueue(private val maxFrames:Int=100) {
    init { require(maxFrames in 1..100) }
    private val frames=ArrayDeque<PcmFrame>()
    @Synchronized fun offer(frame:PcmFrame):FrameOffer {
        val dropped=frames.size==maxFrames
        if(dropped)frames.removeFirst().pcm.fill(0)
        frames.addLast(frame.copy(pcm=frame.pcm.copyOf()))
        return FrameOffer(dropped,frames.size)
    }
    @Synchronized fun poll():PcmFrame?=frames.removeFirstOrNull()
    @Synchronized fun clear(){frames.forEach{it.pcm.fill(0)};frames.clear()}
}
data class AsrHypothesis(val key:RevisionKey,val speaker:Speaker,val language:String?,val original:String,val isFinal:Boolean)
interface StreamingAsr:AutoCloseable {
    val supportedLanguages:Set<String>
    fun accept(frame:PcmFrame):List<AsrHypothesis>
    fun reset()
}
interface OwnedMediaTransport:AutoCloseable {
    val authorizedRemoteAudio:Boolean
    fun start()
    fun stop()
}
interface PersonalVoiceEngine:AutoCloseable {
    fun supports(profile:VoiceProfile,language:String):Boolean
    fun synthesize(approvedDraft:VoiceDraft):Sequence<PcmFrame>
    fun cancel()
}
class LanguageStabilizer(initial:String,private val threshold:Float=.8f) {
    var current=initial;private set
    var epoch=0L;private set
    private var candidate:String?=null
    private var count=0
    fun manual(tag:String) {require(Languages.all.any{it.tag==tag});current=tag;epoch++;candidate=null;count=0}
    fun observe(tag:String,confidence:Float):Boolean {
        if(confidence !in threshold..1f || tag==current || Languages.all.none{it.tag==tag}) {candidate=null;count=0;return false}
        if(candidate==tag)count++ else {candidate=tag;count=1}
        if(count<2)return false
        manual(tag);return true
    }
}
