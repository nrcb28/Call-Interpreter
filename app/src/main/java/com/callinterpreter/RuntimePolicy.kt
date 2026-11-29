package com.callinterpreter

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager
import com.callinterpreter.core.*
import java.io.File

internal object RuntimePolicy {
    fun tier(context:Context):QualityTier{
        val am=context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val power=context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val mem=ActivityManager.MemoryInfo().also{am.getMemoryInfo(it)}
        return quality(RuntimeSignals(thermalSevere=power.currentThermalStatus>=PowerManager.THERMAL_STATUS_SEVERE,
            lowMemory=mem.lowMemory||mem.availMem<512L*1024*1024,batterySaver=power.isPowerSaveMode))
    }
    fun whisperModel(context:Context)=File(context.noBackupFilesDir,"whisper-multilingual.bin")
    fun choose(context:Context,source:String,choice:AsrChoice)=AsrSelection.choose(choice,
        VoskModels(context).ready(source),WhisperEngine.included&&whisperModel(context).isFile,tier(context))
}
