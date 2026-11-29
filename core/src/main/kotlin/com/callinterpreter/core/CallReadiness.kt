package com.callinterpreter.core

/** A ready check is advisory; it does not certify actual audio capture or translation quality. */
object CallReadiness {
    fun ready(engine:AsrChoice?,mtReady:Boolean?)=engine!=null&&mtReady==true
    fun mayConnect(prepared:Boolean?,allowVoiceOnly:Boolean,consent:Boolean)=
        consent&&(prepared==true||prepared==false&&allowVoiceOnly)
}
