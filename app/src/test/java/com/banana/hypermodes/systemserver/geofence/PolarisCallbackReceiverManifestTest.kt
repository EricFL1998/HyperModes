package com.banana.hypermodes.systemserver.geofence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PolarisCallbackReceiverManifestTest {

    @Test
    fun `PolarisCallbackReceiver requires the platform permission used by Polaris`() {
        val appContext = RuntimeEnvironment.getApplication()
        val packageInfo = appContext.packageManager.getPackageInfo(
            appContext.packageName,
            android.content.pm.PackageManager.GET_RECEIVERS
        )

        val receiver = packageInfo.receivers?.find {
            it.name == "com.banana.hypermodes.systemserver.geofence.PolarisCallbackReceiver"
        }

        // Receiver must exist
        assertTrue("PolarisCallbackReceiver not found in manifest", receiver != null)

        // Must be exported (Polaris sends explicit component broadcasts)
        assertTrue(
            "PolarisCallbackReceiver must be exported=true",
            receiver!!.exported
        )

        assertEquals(
            "android.permission.INTERACT_ACROSS_USERS",
            receiver.permission
        )
    }
}
