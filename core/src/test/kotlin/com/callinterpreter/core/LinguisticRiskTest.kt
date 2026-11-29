package com.callinterpreter.core
import kotlin.test.*

class LinguisticRiskTest {
    @Test fun missingNegation(){
        assertTrue("POSSIBLE_NEGATION_MISMATCH" in LinguisticRisk.flags("I do not agree","Estoy de acuerdo","en","es"))
        assertTrue("POSSIBLE_NEGATION_MISMATCH" in LinguisticRisk.flags("No quiero pagar","I want to pay","es","en"))
    }
    @Test fun noFalsePositiveInSimpleExample(){
        assertTrue(LinguisticRisk.flags("I cannot pay 25","No puedo pagar 25","en","es").isEmpty())
    }
    @Test fun unsupportedLanguageDoesNotInventNegation(){
        assertEquals(setOf("NUMBER_MISMATCH"),LinguisticRisk.flags("100","200","zh-Hans","ja"))
    }
}
