package com.callinterpreter.core
import kotlin.test.*
class InviteCanonicalTest {
    @Test fun nonCanonicalAndClosed(){
        val invite=RoomInvite.create()
        val code=invite.code
        RoomInvite.parse(code).use{assertEquals(invite.roomId,it.roomId)}
        val alphabet="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val index=alphabet.indexOf(code.last())
        assertEquals(0,index%4)
        assertFailsWith<IllegalArgumentException>{RoomInvite.parse(code.dropLast(1)+alphabet[index+1])}
        invite.close()
        assertFailsWith<IllegalStateException>{invite.code}
        assertFailsWith<IllegalStateException>{invite.authorization}
        assertFailsWith<IllegalStateException>{invite.codec()}
    }
}
