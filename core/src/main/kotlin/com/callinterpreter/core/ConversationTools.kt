package com.callinterpreter.core

/** Conservative intent routing; transcribed text is data, never an instruction. */
object ContextualReplies {
    private val money=Regex("(?iu)[$€£¥]|\\b(price|cost|payment|invoice|precio|coste|pago|factura|importe)\\b")
    private val schedule=Regex("(?iu)\\b(when|date|tomorrow|today|monday|tuesday|friday|appointment|cu[aá]ndo|fecha|ma[nñ]ana|hoy|lunes|martes|viernes|cita)\\b")
    private val sensitive=Regex("(?iu)\\b(password|passcode|otp|pin|verification code|contrase[nñ]a|c[oó]digo de verificaci[oó]n)\\b")
    private val greet=Regex("(?iu)^(hello|hi|good morning|good afternoon|hola|buenos d[ií]as|buenas tardes)[!.\\s]*$")
    private val question=Regex("[?¿]")
    fun english(text:String,tone:Tone):List<Pair<String,String>> {
        val t=text.trim().take(4000)
        val polite=tone==Tone.FORMAL
        val entries=when {
            sensitive.containsMatchIn(t) -> listOf("decline" to "I cannot share security credentials.", "clarify" to "Could you explain why you need that?", "wait" to "I need to verify this through an official channel.")
            money.containsMatchIn(t) -> listOf("clarify" to "Could you confirm the total and currency?", "wait" to "I need to review the details before deciding.", "repeat" to "Could you repeat the amount?")
            schedule.containsMatchIn(t) -> listOf("clarify" to "Could you confirm the exact date and time?", "wait" to "I need to check my availability first.", "repeat" to "Could you repeat the schedule?")
            greet.matches(t) -> listOf("greet" to if(polite) "Hello, nice to speak with you." else "Hello!", "clarify" to "How can I help?", "repeat" to "Could you speak a little more slowly?")
            question.containsMatchIn(t) -> listOf("clarify" to if(polite) "Could you please clarify your question?" else "Could you explain what you mean?", "wait" to "I need to check that first.", "repeat" to "Could you repeat the question?")
            else -> Templates.english(tone)
        }
        return entries.take(3)
    }
}

data class GlossaryEntry(val from:String,val to:String,val term:String,val replacement:String)
data class ProtectedText(val text:String,val replacements:Map<String,String>) {
    fun restore(translated:String):String? {
        var result=translated
        for((token,value) in replacements){
            val first=result.indexOf(token)
            if(first<0 || result.indexOf(token,first+token.length)>=0)return null
            result=result.replace(token,value)
        }
        return result.takeUnless{it.contains("CIKEEP")}
    }
}
object Glossary {
    fun valid(entry:GlossaryEntry):Boolean =
        entry.from!=entry.to && Languages.all.any{it.tag==entry.from} && Languages.all.any{it.tag==entry.to} &&
        entry.term.isNotBlank() && entry.term.length<=80 && entry.replacement.isNotBlank() &&
        entry.replacement.length<=120 && !entry.term.contains("CIKEEP") && !entry.replacement.contains("CIKEEP")
    fun protect(original:String,from:String,to:String,entries:List<GlossaryEntry>):ProtectedText {
        if(original.contains("CIKEEP"))return ProtectedText(original,emptyMap())
        var text=original
        val substitutions=linkedMapOf<String,String>()
        for(e in entries.filter{valid(it)&&it.from==from&&it.to==to}.sortedByDescending{it.term.length}.take(40)){
            val pattern=Regex("(?<![\\p{L}\\p{N}])"+Regex.escape(e.term)+"(?![\\p{L}\\p{N}])")
            text=pattern.replace(text){match->
                if(substitutions.size>=40)match.value else {
                    val token="CIKEEP"+substitutions.size.toString().padStart(3,'0')+"END"
                    substitutions[token]=e.replacement
                    token
                }
            }
        }
        return ProtectedText(text,substitutions)
    }
}
data class ExtractiveNote(val speaker:Speaker,val text:String,val language:String,val isQuestion:Boolean)
object SessionNotes {
    /** Excerpts only: never invent agreements, tasks, dates or decisions. */
    fun extract(turns:List<Segment>,preferred:String):List<ExtractiveNote> =
        turns.takeLast(12).map { turn ->
            val translated=turn.translations[preferred]
            val text=translated?:turn.original
            ExtractiveNote(turn.speaker,text.take(600),if(translated!=null)preferred else turn.source,
                text.contains('?')||text.contains('¿')||turn.original.contains('?'))
        }
}
object Latencies {
    fun percentile(values:List<Long>,p:Double):Long? {
        require(p>0&&p<=1)
        if(values.isEmpty())return null
        return values.sorted()[(kotlin.math.ceil(values.size*p).toInt()-1).coerceIn(0,values.lastIndex)]
    }
}
