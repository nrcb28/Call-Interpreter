package com.callinterpreter

import android.os.SystemClock
import java.util.UUID

internal data class ManualCaption(val original:String,val translation:String,val language:String)
internal object ManualCaptionHandoff {
    private data class Pending(val id:String,val value:ManualCaption,val expires:Long)
    private var pending:Pending?=null
    @Synchronized fun offer(original:String,translation:String,language:String):String{
        val id=UUID.randomUUID().toString()
        pending=Pending(id,ManualCaption(original.take(4000),translation.take(4000),language.take(16)),SystemClock.elapsedRealtime()+10_000)
        return id
    }
    @Synchronized fun take(id:String):ManualCaption?{
        val item=pending?:return null
        if(SystemClock.elapsedRealtime()>item.expires){pending=null;return null}
        if(item.id!=id)return null
        pending=null
        return item.value
    }
    @Synchronized fun clear(){pending=null}
}
