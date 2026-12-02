package com.banana.hypermodes.systemserver.geofence

import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import com.banana.hypermodes.R
import com.banana.hypermodes.automation.AutomationIntentDispatch
import com.banana.hypermodes.protocol.Protocol
import com.banana.hypermodes.proxy.PolarisProxyContract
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
    fun `module package agrees across the manifest and runtime contracts`() {
        val packageName = "io.github.ericfl1998.hypermodes"
        val context = RuntimeEnvironment.getApplication()
        assertEquals(packageName, context.packageName)
        assertEquals(packageName, Protocol.MODULE_PACKAGE)
        assertEquals(packageName, PolarisContract.CALLBACK_PACKAGE)

        val info = context.packageManager.getPackageInfo(
            packageName, PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS
        )
        val authorities = info.providers.orEmpty().map { it.authority }.toSet()
        assertEquals("$packageName.provider.polaris", PolarisProxyContract.AUTHORITY)
        assertEquals("$packageName.provider.automation-intent", AutomationIntentDispatch.AUTHORITY)
        assertTrue(authorities.containsAll(listOf(PolarisProxyContract.AUTHORITY, AutomationIntentDispatch.AUTHORITY)))

        assertEquals("$packageName.permission.CONTROL", Protocol.PERMISSION_CONTROL)
        val permission = info.permissions.orEmpty().single { it.name == Protocol.PERMISSION_CONTROL }
        assertEquals(PermissionInfo.PROTECTION_SIGNATURE, permission.protection)
        assertTrue(info.requestedPermissions.orEmpty().contains(Protocol.PERMISSION_CONTROL))
        assertTrue(context.resources.getStringArray(R.array.xposed_scope).contains(packageName))
    }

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
