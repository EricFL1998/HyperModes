package com.banana.hypermodes.proxy

import android.os.Bundle
import android.os.Process
import com.banana.hypermodes.systemserver.geofence.PolarisContract
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBinder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PolarisProxyProviderTest {
    @After
    fun resetCallingIdentity() {
        ShadowBinder.reset()
    }

    @Test
    fun `ordinary callers cannot access the proxy`() {
        ShadowBinder.setCallingUid(Process.myUid() + 1)
        val provider = PolarisProxyProvider()

        assertThrows(SecurityException::class.java) {
            provider.call(PolarisProxyContract.METHOD_IS_CONNECTED, null, null)
        }
    }

    @Test
    fun `system callers can read the disconnected state`() {
        ShadowBinder.setCallingUid(Process.SYSTEM_UID)
        val provider = PolarisProxyProvider()

        val result = requireNotNull(provider.call(PolarisProxyContract.METHOD_IS_CONNECTED, null, null))

        assertTrue(result.getBoolean(PolarisProxyContract.RESULT_SUCCESS))
        assertFalse(result.getBoolean(PolarisProxyContract.RESULT_IS_CONNECTED))
    }

    @Test
    fun `firmware map provides only definite status for enrolled fences`() {
        val vendorResult = Bundle().apply {
            putSerializable("mapStatus", hashMapOf(
                "inside" to PolarisContract.STATUS_IN,
                "outside" to PolarisContract.STATUS_OUT,
                "unknown" to PolarisContract.STATUS_UNKNOWN,
                "not-enrolled" to PolarisContract.STATUS_IN
            ))
        }

        val result = readPolarisFenceStatuses(vendorResult, setOf("inside", "outside", "unknown"))

        assertEquals(setOf("inside", "outside"), result.keySet())
        assertEquals(PolarisContract.STATUS_IN, result.getInt("inside"))
        assertEquals(PolarisContract.STATUS_OUT, result.getInt("outside"))
    }
}
