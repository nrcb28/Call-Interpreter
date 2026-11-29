package com.callinterpreter.core

import java.util.UUID
import java.security.MessageDigest

enum class Mode { PHONE_COMPANION, FACE_TO_FACE, VOIP }
enum class Speaker { LOCAL, REMOTE, UNKNOWN }
enum class Tone { NEUTRAL, FORMAL, CASUAL }
enum class Stage { IDLE, ACTIVE, PAUSED, DEGRADED, ENDED }
enum class Capability { TEXT_MT, ASR, TTS, REPLY, PERSONAL_VOICE }
data class Language(val tag: String, val name: String, val engineTag: String = tag)
object Languages {
    val all = listOf(
        Language("es","Español"), Language("en","English"), Language("fr","Français"),
        Language("de","Deutsch"), Language("it","Italiano"), Language("pt","Português"),
        Language("zh-Hans","简体中文","zh"), Language("ja","日本語"), Language("ru","Русский"),
        Language("ar","العربية"), Language("ko","한국어"), Language("hi","हिन्दी"),
        Language("tr","Türkçe"), Language("nl","Nederlands"), Language("pl","Polski"),
        Language("uk","Українська"), Language("ro","Română"), Language("el","Ελληνικά"),
        Language("sv","Svenska"), Language("no","Norsk"), Language("da","Dansk"),
        Language("fi","Suomi"), Language("cs","Čeština"), Language("he","עברית"),
        Language("th","ไทย"), Language("vi","Tiếng Việt"), Language("id","Bahasa Indonesia"),
        Language("fa","فارسی"), Language("bn","বাংলা"), Language("ur","اردو"))
    fun engine(tag: String) = all.first { it.tag == tag }.engineTag
}
data class SourceCapabilities(val manualText:Boolean, val localAudio:Boolean, val remoteAudio:Boolean)
object Capabilities {
    // Do not advertise integration until a real adapter is connected.
    fun current(mode:Mode) = when(mode) {
        Mode.PHONE_COMPANION -> SourceCapabilities(true,false,false)
        Mode.FACE_TO_FACE -> SourceCapabilities(true,false,false)
        Mode.VOIP -> SourceCapabilities(false,false,false)
    }
}
data class Segment(val id:Long, val revision:Int, val speaker:Speaker, val original:String,
    val source:String, val translations:Map<String,String>, val risks:Set<String> = emptySet())
data class Reply(val foreign:String, val native:String, val intent:String)
object Templates {
    fun english(tone:Tone):List<Pair<String,String>> = when(tone) {
        Tone.FORMAL -> listOf("clarify" to "Could you please repeat that more slowly?", "confirm" to "Could you confirm the details?", "wait" to "I will need to check that first.")
        Tone.CASUAL -> listOf("clarify" to "Could you say that again?", "confirm" to "Can you confirm the details?", "wait" to "Let me check first.")
        Tone.NEUTRAL -> listOf("clarify" to "Could you repeat that?", "confirm" to "Could you confirm the details?", "wait" to "I need to check first.")
    }
}
object LinguisticRisk {
    private val digits = Regex("\\p{Nd}+")
    private val negatives=mapOf(
        "en" to Regex("(?iu)\\b(no|not|never|cannot|neither|none|without)\\b|n['’]t\\b"),
        "es" to Regex("(?iu)\\b(no|nunca|jam[aá]s|ning[uú]n[oa]?|sin|tampoco)\\b"),
        "fr" to Regex("(?iu)\\b(ne|pas|jamais|aucun[e]?|sans)\\b|n['’]"),
        "de" to Regex("(?iu)\\b(nicht|kein(?:e|en|em|er|es)?|nie|ohne)\\b"),
        "it" to Regex("(?iu)\\b(non|mai|nessun[oa]?|senza)\\b"),
        "pt" to Regex("(?iu)\\b(n[aã]o|nunca|jamais|nenhum[a]?|sem)\\b")
    )
    fun flags(original:String,translated:String,from:String?=null,to:String?=null):Set<String> = buildSet {
        if(digits.findAll(original).map{it.value}.toList()!=digits.findAll(translated).map{it.value}.toList())
            add("NUMBER_MISMATCH")
        val source=negatives[from];val target=negatives[to]
        if(source!=null && target!=null && source.containsMatchIn(original)!=target.containsMatchIn(translated))
            add("POSSIBLE_NEGATION_MISMATCH")
    }
}
data class RevisionKey(val session:String,val turn:Long,val revision:Int,val epoch:Long)
class RevisionGate {
    private var session = UUID.randomUUID().toString()
    private var turn = 0L
    private var epoch = 0L
    private var latest:RevisionKey? = null
    @Synchronized fun begin():RevisionKey = RevisionKey(session,++turn,0,epoch).also { latest=it }
    @Synchronized fun invalidate() { epoch++; latest=null }
    @Synchronized fun reset() { session=UUID.randomUUID().toString(); turn=0; invalidate() }
    @Synchronized fun accepts(key:RevisionKey)=key==latest
}
data class RuntimeSignals(val permissionRevoked:Boolean=false,val audioUnavailable:Boolean=false,
    val thermalSevere:Boolean=false,val lowMemory:Boolean=false,val batterySaver:Boolean=false,val queueMs:Long=0)
enum class QualityTier { FULL, ECONOMY, ESSENTIAL, STOP }
fun quality(s:RuntimeSignals)=when {
    s.permissionRevoked || s.audioUnavailable -> QualityTier.STOP
    s.thermalSevere || s.lowMemory -> QualityTier.ESSENTIAL
    s.batterySaver || s.queueMs>700 -> QualityTier.ECONOMY
    else -> QualityTier.FULL
}
data class VoiceProfile(val id:String,val modelId:String,val languages:Set<String>,val consentEpoch:Long,val enabled:Boolean)
data class VoiceDraft(val key:RevisionKey,val language:String,val text:String,val profileId:String,val consentEpoch:Long)
data class Approval(val token:String,val fingerprint:String,val expiresAtMs:Long)
class VoiceApprovalGate(private val now:()->Long) {
    private var pending:Approval?=null
    private fun digest(d:VoiceDraft):String = MessageDigest.getInstance("SHA-256")
        .digest(listOf(d.key.session,d.key.turn.toString(),d.key.revision.toString(),d.key.epoch.toString(),d.language,d.text,d.profileId,d.consentEpoch.toString())
        .joinToString("") { it.length.toString()+":"+it }.toByteArray()).joinToString("") { "%02x".format(it) }
    @Synchronized fun approve(d:VoiceDraft, profile:VoiceProfile, disclosed:Boolean, emergency:Boolean):Approval {
        pending=null
        require(disclosed && !emergency && profile.enabled && profile.id==d.profileId &&
            profile.consentEpoch==d.consentEpoch && d.language in profile.languages && d.text.isNotBlank())
        return Approval(UUID.randomUUID().toString(),digest(d),now()+30_000).also { pending=it }
    }
    @Synchronized fun consume(a:Approval,d:VoiceDraft,profile:VoiceProfile,activeKey:RevisionKey,disclosed:Boolean,emergency:Boolean):Boolean {
        val p=pending; pending=null
        return p==a && now()<a.expiresAtMs && a.fingerprint==digest(d) && activeKey==d.key &&
            disclosed && !emergency && profile.enabled && profile.id==d.profileId &&
            profile.consentEpoch==d.consentEpoch && d.language in profile.languages
    }
    @Synchronized fun revoke() { pending=null }
}
