package com.banana.hypermodes.proxy

import android.os.Process
import org.junit.After
import org.junit.Assert.assertFalse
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
}
