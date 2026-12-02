package com.banana.hypermodes.automation

import android.content.pm.PackageManager
import android.os.Binder
import android.os.Bundle
import android.os.Process
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric.setupContentProvider
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBinder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AutomationIntentProviderTest {
    private val app = RuntimeEnvironment.getApplication()

    @After
    fun resetCallingIdentity() {
        ShadowBinder.reset()
    }

    @Test
    fun `bridge is protected by a platform permission`() {
        val appInfo = app.packageManager.getPackageInfo(
            app.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PROVIDERS.toLong())
        )
        val info = appInfo.providers.orEmpty().single { it.authority == AUTHORITY }

        assertEquals(app.packageName, info.packageName)
        assertTrue(info.exported)
        assertFalse(info.grantUriPermissions)
        assertEquals("android.permission.INTERACT_ACROSS_USERS", info.readPermission)
        assertEquals("android.permission.INTERACT_ACROSS_USERS", info.writePermission)
    }

    @Test
    fun `only calls from the system uid can send`() {
        val provider = setupContentProvider(AutomationIntentProvider::class.java)
        ShadowBinder.setCallingUid(Process.myUid())

        assertThrows(SecurityException::class.java) {
            provider.call("send_broadcast", "com.example.RECEIVE", target("com.example.receiver"))
        }
        assertTrue(shadowOf(app).broadcastIntents.isEmpty())
    }

    @Test
    fun `system requests submit the selected action and package through the app`() {
        val provider = setupContentProvider(AutomationIntentProvider::class.java)
        ShadowBinder.setCallingUid(Process.SYSTEM_UID)

        val result = provider.call("send_broadcast", "com.example.RECEIVE", target("com.example.receiver"))

        assertTrue(result?.getBoolean("submitted") == true)
        val broadcast = shadowOf(app).broadcastIntents.single()
        assertEquals("com.example.RECEIVE", broadcast.action)
        assertEquals("com.example.receiver", broadcast.`package`)
        assertEquals(Process.SYSTEM_UID, Binder.getCallingUid())
    }

    @Test
    fun `missing or malformed packages fail instead of becoming global broadcasts`() {
        val provider = setupContentProvider(AutomationIntentProvider::class.java)
        ShadowBinder.setCallingUid(Process.SYSTEM_UID)

        val missing = provider.call("send_broadcast", "com.example.RECEIVE", null)
        val malformed = provider.call("send_broadcast", "com.example.RECEIVE", target("invalid package"))

        assertFalse(missing?.getBoolean("submitted") == true)
        assertFalse(malformed?.getBoolean("submitted") == true)
        assertTrue(shadowOf(app).broadcastIntents.isEmpty())
    }

    private fun target(packageName: String) = Bundle().apply { putString("target_package", packageName) }

    companion object {
        private const val AUTHORITY = "com.banana.hypermodes.provider.automation-intent"
    }
}
