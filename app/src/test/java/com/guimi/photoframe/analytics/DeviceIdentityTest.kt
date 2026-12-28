package com.guimi.photoframe.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceIdentityTest {

    @Test
    fun deriveStableDeviceIdIsDeterministicForValidAndroidId() {
        val id1 = DeviceIdentity.deriveStableDeviceId("8a9f234c910be771", "fallback-1")
        val id2 = DeviceIdentity.deriveStableDeviceId("8a9f234c910be771", "fallback-2")
        val other = DeviceIdentity.deriveStableDeviceId("5511aa22cc33dd44", "fallback-1")

        assertTrue(id1.startsWith("aql_"))
        assertEquals(16, id1.length)
        assertEquals(id1, id2)
        assertNotEquals(id1, other)
    }

    @Test
    fun deriveStableDeviceIdFallsBackWhenAndroidIdIsInvalidOrBlank() {
        val id1 = DeviceIdentity.deriveStableDeviceId("", "uuid-alpha")
        val id2 = DeviceIdentity.deriveStableDeviceId("9774d56d682e549c", "uuid-beta")
        assertTrue(id1.startsWith("aql_"))
        assertTrue(id2.startsWith("aql_"))
        assertNotEquals(id1, id2)
    }
}
