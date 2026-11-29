package com.callinterpreter.core
import kotlin.test.*
class PartialCaptionsTest{
    @Test fun staleResults(){
        val gate=PartialCaptions()
        val a=gate.offer("Hello")!!
        assertNull(gate.offer(" Hello "))
        val b=gate.offer("Hello there")!!
        assertFalse(gate.accepts(a));assertTrue(gate.accepts(b))
        gate.invalidate();assertFalse(gate.accepts(b))
        val c=gate.offer("Hello there")!!
        assertFalse(gate.accepts(b));assertTrue(gate.accepts(c))
    }
    @Test fun blankAndIndependent(){
        val rx=PartialCaptions();val tx=PartialCaptions()
        val a=rx.offer("hello")!!
        val b=tx.offer("hola")!!
        val blank=rx.offer("")!!
        assertFalse(rx.accepts(a));assertTrue(rx.accepts(blank));assertTrue(tx.accepts(b))
    }
}
