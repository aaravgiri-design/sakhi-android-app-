package com.sakhi.app.ring

import org.junit.Assert.assertEquals
import org.junit.Test

class ReconnectPolicyTest {

    @Test
    fun `schedule is two five ten thirty then sixty seconds`() {
        assertEquals(2_000L, ReconnectPolicy.delayForAttempt(1))
        assertEquals(5_000L, ReconnectPolicy.delayForAttempt(2))
        assertEquals(10_000L, ReconnectPolicy.delayForAttempt(3))
        assertEquals(30_000L, ReconnectPolicy.delayForAttempt(4))
        assertEquals(60_000L, ReconnectPolicy.delayForAttempt(5))
        assertEquals(60_000L, ReconnectPolicy.delayForAttempt(6))
        assertEquals(60_000L, ReconnectPolicy.delayForAttempt(50))
    }

    @Test
    fun `first retry is two seconds even for odd inputs`() {
        assertEquals(2_000L, ReconnectPolicy.delayForAttempt(0))
        assertEquals(2_000L, ReconnectPolicy.delayForAttempt(-3))
    }
}
