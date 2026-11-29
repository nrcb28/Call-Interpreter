package com.callinterpreter

import android.content.Context

internal class TelecomBridge(context:Context):AutoCloseable {
    companion object {const val included=false}
    suspend fun activate(id:String,onDisconnected:()->Unit,onMute:(Boolean)->Unit,onRoute:(String)->Unit):Boolean=false
    override fun close(){}
}
