package com.callinterpreter

import android.content.Context
internal class RtcEngine(context:Context,onStatus:(String)->Unit):AutoCloseable {
    companion object{const val included=false}
    fun start(endpoint:String,invite:String,stun:String){ }
    fun mute(value:Boolean){ }
    override fun close(){ }
}
