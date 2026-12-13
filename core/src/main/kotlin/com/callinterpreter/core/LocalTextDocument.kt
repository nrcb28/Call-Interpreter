package com.callinterpreter.core

/** Strict, plain UTF-8 TXT or simple SRT; no markup interpretation. */
enum class LocalDocumentKind { TXT, SRT }
data class DocumentLine(val text:String,val translate:Boolean)
object LocalTextDocument {
    const val MAX_BYTES=65536
    const val MAX_LINES=500
    const val MAX_LINE=2000
    private val timing=Regex("""\d{2}:[0-5]\d:[0-5]\d,\d{3} --> \d{2}:[0-5]\d:[0-5]\d,\d{3}""")
    fun parse(text:String,kind:LocalDocumentKind):List<DocumentLine>{
        require(text.toByteArray(Charsets.UTF_8).size<=MAX_BYTES)
        val lines=text.removePrefix("\uFEFF").replace("\r\n","\n").replace('\r','\n').split('\n')
        require(lines.size<=MAX_LINES&&lines.all{it.length<=MAX_LINE&&it.none{c->c.isISOControl()&&c!='\t'}})
        if(kind==LocalDocumentKind.TXT)return lines.map{DocumentLine(it,it.isNotBlank())}
        val result=mutableListOf<DocumentLine>()
        var state=0
        for(line in lines){
            if(line.isBlank()){
                require(state==0||state==3)
                result.add(DocumentLine(line,false));state=0;continue
            }
            when(state){
                0->{require(line.matches(Regex("[0-9]{1,9}")));result.add(DocumentLine(line,false));state=1}
                1 -> {
                    require(timing.matches(line))
                    // Fixed-width timestamps sort chronologically, including milliseconds.
                    require(line.substringBefore(" --> ") < line.substringAfter(" --> "))
                    result.add(DocumentLine(line,false))
                    state = 2
                }
                else->{require(!line.contains("-->")&&!line.contains('<')&&!line.contains('>'));result.add(DocumentLine(line,true));state=3}
            }
        }
        require(state==0||state==3)
        return result
    }
    fun validReplacement(text:String)=text.isNotBlank()&&text.length<=MAX_LINE&&text.none{it.isISOControl()}&&
        !text.contains("-->")&&!text.contains('<')&&!text.contains('>')
}
