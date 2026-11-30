package com.callinterpreter

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManualTranslatorHandoffTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun handoffIsSingleUseAndRejectsUnsupportedPairs() {
        val intent = ManualTranslatorHandoff.intent(context, "fr", "de")
        val copy = Intent(intent)

        assertEquals(ManualTranslatorHandoff.LanguagePair("fr", "de"), ManualTranslatorHandoff.take(intent))
        assertNull(ManualTranslatorHandoff.take(copy))
        assertNull(ManualTranslatorHandoff.take(ManualTranslatorHandoff.intent(context, "en", "en")))
        assertNull(ManualTranslatorHandoff.take(ManualTranslatorHandoff.intent(context, "invalid", "es")))
    }

    @Test fun inactiveTranslatorReceivesThePairWithoutSavingPreferences() {
        val preferences = PreferenceStore(context)
        val before = preferences.load()
        val intent = ManualTranslatorHandoff.intent(context, "fr", "de")
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[InterpreterViewModel::class.java]
                assertEquals("fr", model.state.source)
                assertEquals("de", model.state.native)
                assertEquals(before, preferences.load())
            }
        }
    }

    @Test fun anActiveTranslatorKeepsItsLanguagesAndDraft() {
        SetupStore(context).complete()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[InterpreterViewModel::class.java]
                model.setSource("en")
                model.setNative("es")
                model.start(authorized = true)
                model.input("Borrador pendiente")
                activity.startActivity(ManualTranslatorHandoff.intent(activity, "fr", "de"))
            }

            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[InterpreterViewModel::class.java]
                assertTrue(model.state.active)
                assertEquals("en", model.state.source)
                assertEquals("es", model.state.native)
                assertEquals("Borrador pendiente", model.state.input)
            }
        }
    }
}
