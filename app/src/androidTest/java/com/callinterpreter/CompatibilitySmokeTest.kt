package com.callinterpreter

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CompatibilitySmokeTest {
    @Suppress("DEPRECATION")
    @Test fun noPrivilegedPermissionsOrExportedServices(){
        val context=ApplicationProvider.getApplicationContext<Context>()
        val info=context.packageManager.getPackageInfo(context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_ACTIVITIES)
        val requested=info.requestedPermissions.orEmpty().toSet()
        assertFalse(Manifest.permission.READ_CALL_LOG in requested)
        assertFalse(Manifest.permission.CALL_PHONE in requested)
        assertFalse("android.permission.CAPTURE_AUDIO_OUTPUT" in requested)
        assertFalse("android.permission.READ_PHONE_STATE" in requested)
        assertTrue(info.services.orEmpty().filter{it.name.startsWith("com.callinterpreter.") && !it.name.endsWith(".NativeCaptionService")}.none{it.exported})
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE",info.services.orEmpty().first{it.name.endsWith(".NativeCaptionService")}.permission)
        assertTrue(info.activities.orEmpty().filter{it.name.startsWith("com.callinterpreter.") && !it.name.endsWith(".MainActivity")}.none{it.exported})
        assertEquals(29,context.applicationInfo.minSdkVersion)
        assertEquals(35,context.applicationInfo.targetSdkVersion)
    }
    @Test fun startsAndRecreatesWithoutStartingCapture(){
        SetupStore(ApplicationProvider.getApplicationContext<Context>()).complete()
        ActivityScenario.launch(MainActivity::class.java).use{scenario->
            scenario.onActivity{
                assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE!=0)
                assertFalse(VoipServiceStore.isActive())
                assertNull(LiveStore.state.value.session)
            }
            scenario.recreate()
            scenario.onActivity{
                assertFalse(VoipServiceStore.isActive())
                assertNull(LiveStore.state.value.session)
            }
        }
    }
    @Test fun setupDoesNotStartCapture(){
        ActivityScenario.launch(SetupActivity::class.java).use{scenario->
            scenario.onActivity{
                assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE!=0)
                assertFalse(VoipServiceStore.isActive())
                assertNull(LiveStore.state.value.session)
            }
            scenario.recreate()
            scenario.onActivity{assertFalse(VoipServiceStore.isActive());assertNull(LiveStore.state.value.session)}
        }
    }
    @Test fun manualCaptionConsumedOnlyOnce(){
        val id=ManualCaptionHandoff.offer("Hello.","Hola.","es")
        assertNull(ManualCaptionHandoff.take("wrong"))
        assertEquals("Hola.",ManualCaptionHandoff.take(id)?.translation)
        assertNull(ManualCaptionHandoff.take(id))
        val second=ManualCaptionHandoff.offer("Bye.","Adiós.","es")
        ManualCaptionHandoff.clear()
        assertNull(ManualCaptionHandoff.take(second))
    }
    @Test fun nativeCaptionStartsIdleAndRecreatesWithoutCapture(){
        ActivityScenario.launch(NativeCaptionActivity::class.java).use{scenario->
            scenario.onActivity{
                assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE!=0)
                assertEquals(0,NativeCaptionSession.state.value.phase)
                assertEquals("",NativeCaptionSession.state.value.caption)
                assertFalse(VoipServiceStore.isActive())
                assertNull(LiveStore.state.value.session)
            }
            scenario.recreate()
            scenario.onActivity{assertEquals(0,NativeCaptionSession.state.value.phase);assertEquals("",NativeCaptionSession.state.value.caption)}
        }
        assertEquals(0,NativeCaptionSession.state.value.phase)
    }
    @Test fun fullNativeRuntimesLoadOnDeviceAbi() {
        assertTrue(BuildConfig.MLKIT_INCLUDED)
        assertTrue(NanoEngine.included)
        assertTrue(PocketVoiceEngine.included)
        assertTrue(WhisperEngine.included)
        assertTrue(VoskRuntime.included)
        assertTrue(TelecomBridge.included)
        assertTrue(RtcEngine.included)
        listOf(
            "ci_whisper", "jnidispatch", "vosk", "jingle_peerconnection_so",
            "onnxruntime", "sherpa-onnx-jni", "translate_jni", "language_id_l2c_jni"
        ).forEach(System::loadLibrary)
    }

    @Test fun languageCatalogHasUniqueTags(){
        val tags=com.callinterpreter.core.Languages.all.map{it.tag}
        assertEquals(30,tags.size)
        assertEquals(tags.size,tags.toSet().size)
        if(!VoskRuntime.included){
            val context=ApplicationProvider.getApplicationContext<Context>()
            assertFalse(VoskModels(context).ready("en"))
        }
        assertTrue(Build.VERSION.SDK_INT>=29)
    }
}
