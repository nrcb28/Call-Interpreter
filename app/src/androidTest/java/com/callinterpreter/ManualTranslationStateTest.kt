package com.callinterpreter

import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.callinterpreter.core.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManualTranslationStateTest {
    @Test fun reselectingManualModeKeepsDraftAndConsent() {
        SetupStore(ApplicationProvider.getApplicationContext()).complete()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[InterpreterViewModel::class.java]
                model.setMode(Mode.PHONE_COMPANION)
                model.start(authorized = true)
                model.input("Mi borrador")
                model.setMode(Mode.PHONE_COMPANION)

                assertEquals("Mi borrador", model.state.input)
                assertTrue(model.state.active)
            }
        }
    }

    @Test fun unconfirmedSharedTextSurvivesConfigurationChange() {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
            .setAction(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "Texto de prueba")
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            scenario.recreate()
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[InterpreterViewModel::class.java]
                assertEquals("Texto de prueba", model.pendingSharedText)
                assertEquals("", model.state.input)
            }
        }
    }
}
