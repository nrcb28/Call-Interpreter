package com.callinterpreter.core
import kotlin.test.*

class SecureMediaTest {
    @Test fun encryptedRoundtripAndReplay(){
        RoomInvite.create().use { invitation ->
            RoomInvite.parse(invitation.code).use { other ->
                assertEquals(invitation.roomId,other.roomId)
                assertEquals(invitation.authorization,other.authorization)
                invitation.codec().use { a -> other.codec().use { b ->
                    val plain=ByteArray(640){it.toByte()}
                    val packet=a.seal(plain)
                    assertEquals(668,packet.size)
                    assertFalse(plain.contentEquals(packet))
                    assertContentEquals(plain,b.open(packet).pcm)
                    assertFails{b.open(packet)}
                    val dropped=a.seal(plain)
                    assertEquals(668,dropped.size)
                    val next=a.seal(plain)
                    assertEquals(1L,b.open(next).gap)
                    val tampered=a.seal(plain)
                    tampered[tampered.lastIndex]=(tampered.last().toInt() xor 1).toByte()
                    assertFails{b.open(tampered)}
                } }
            }
        }
    }
    @Test fun unrelatedInvitationRejected(){
        RoomInvite.create().use{one->RoomInvite.create().use{two->
            one.codec().use{a->two.codec().use{b->assertFails{b.open(a.seal(ByteArray(640)))}}}
        }}
    }
}
