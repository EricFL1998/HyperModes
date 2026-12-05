package com.banana.hypermodes.bridge

import android.os.Bundle
import android.os.Process
import com.banana.hypermodes.data.DefaultModes
import com.banana.hypermodes.data.ModeConfigTestProvider
import com.banana.hypermodes.data.ModeStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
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
class WatchModeProviderTest {
    private val app = RuntimeEnvironment.getApplication()
    private val provider = setupContentProvider(WatchModeProvider::class.java)
    private val callerPid = Process.myPid() + 1
    private val callerUid = Process.myUid() + 1
    private val permission = "${app.packageName}.permission.WATCH_MODE_CONTROL"

    @Before
    fun setUp() {
        ModeConfigTestProvider(app).install()
        assertTrue(ModeStore.save(app, DefaultModes.get()))
        ShadowBinder.setCallingPid(callerPid)
        ShadowBinder.setCallingUid(callerUid)
    }

    @After
    fun resetCallingIdentity() = ShadowBinder.reset()

    @Test
    fun `authorized caller changes mode without creating an activity`() {
        shadowOf(provider).setCallingPackage("io.github.ericfl1998.watchsync")
        shadowOf(app).grantPermissions(callerPid, callerUid, permission)

        val result = provider.call("set_mode", "dnd", request())

        assertTrue(result?.getBoolean("applied") == true)
        assertEquals("dnd", ModeStore.getCurrentActiveModeId(app))
    }

    @Test
    fun `matching package without the signature permission is rejected`() {
        shadowOf(provider).setCallingPackage("io.github.ericfl1998.watchsync")

        assertThrows(SecurityException::class.java) { provider.call("set_mode", "dnd", request()) }
        assertEquals(null, ModeStore.getCurrentActiveModeId(app))
    }

    @Test
    fun `signature permission alone does not authorize another package`() {
        shadowOf(provider).setCallingPackage("example.other")
        shadowOf(app).grantPermissions(callerPid, callerUid, permission)

        assertThrows(SecurityException::class.java) { provider.call("set_mode", "dnd", request()) }
        assertEquals(null, ModeStore.getCurrentActiveModeId(app))
    }

    private fun request() = Bundle().apply {
        putBoolean("active", true)
        putLong("issued_at", System.currentTimeMillis())
    }
}
