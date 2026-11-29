package com.callinterpreter

import android.content.Context
import com.callinterpreter.core.*

/** Only non-content preferences are persisted. No credentials, voice data, text or consent. */
internal data class UserPreferences(val source:String="en",val native:String="es",val tone:Tone=Tone.NEUTRAL,
    val asr:AsrChoice=AsrChoice.AUTO,val largeCaptions:Boolean=true)
internal class PreferenceStore(context:Context){
    private val prefs=context.getSharedPreferences("interpreter-settings-v1",Context.MODE_PRIVATE)
    private fun tag(value:String?,fallback:String)=value?.takeIf{v->Languages.all.any{it.tag==v}}?:fallback
    fun load():UserPreferences=UserPreferences(
        tag(prefs.getString("source",null),"en"),tag(prefs.getString("native",null),"es"),
        runCatching{Tone.valueOf(prefs.getString("tone",null).orEmpty())}.getOrDefault(Tone.NEUTRAL),
        runCatching{AsrChoice.valueOf(prefs.getString("asr",null).orEmpty())}.getOrDefault(AsrChoice.AUTO),
        prefs.getBoolean("largeCaptions",true))
    fun save(value:UserPreferences){
        prefs.edit().clear().putString("source",tag(value.source,"en")).putString("native",tag(value.native,"es"))
            .putString("tone",value.tone.name).putString("asr",value.asr.name)
            .putBoolean("largeCaptions",value.largeCaptions).apply()
    }
    fun clear(){prefs.edit().clear().apply()}
}
