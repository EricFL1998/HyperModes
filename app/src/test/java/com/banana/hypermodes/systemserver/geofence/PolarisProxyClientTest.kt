package com.banana.hypermodes.systemserver.geofence

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import com.banana.hypermodes.proxy.PolarisProxyContract
import com.banana.hypermodes.systemserver.config.ComplexTrigger
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PolarisProxyClientTest {
    @Test
    fun `a new vendor connection reenrolls unchanged fences`() {
        val provider = FakeProxy()
        ShadowContentResolver.registerProviderInternal(PolarisProxyContract.AUTHORITY, provider)
        val client = PolarisProxyClient(RuntimeEnvironment.getApplication())
        val config = ComplexTrigger.Location("test-fence", 22.5, 114.1, 100, transition = "ARRIVE")
        val triggers = listOf(Triple("test_mode", config.id, config))

        client.updateTriggers(triggers)
        client.updateTriggers(triggers)
        provider.session = "replacement"
        client.updateTriggers(triggers)

        assertEquals(listOf("first", "replacement"), provider.enrollments)
    }

    @Test
    fun `a status refresh accepts only known states for module fences`() {
        val provider = FakeProxy().apply {
            statuses.putInt("hypermodes_mode_inside", PolarisContract.STATUS_IN)
            statuses.putInt("hypermodes_mode_outside", PolarisContract.STATUS_OUT)
            statuses.putInt("hypermodes_mode_unknown", PolarisContract.STATUS_UNKNOWN)
            statuses.putInt("other_fence", PolarisContract.STATUS_IN)
        }
        ShadowContentResolver.registerProviderInternal(PolarisProxyContract.AUTHORITY, provider)

        val observations = PolarisProxyClient(RuntimeEnvironment.getApplication()).readFenceStatuses()

        assertEquals(setOf(
            PolarisCallback("hypermodes_mode_inside", PolarisContract.EVENT_ENTER),
            PolarisCallback("hypermodes_mode_outside", PolarisContract.EVENT_EXIT)
        ), observations.toSet())
    }

    private class FakeProxy : ContentProvider() {
        var session = "first"
        val enrollments = mutableListOf<String>()
        val statuses = Bundle()

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle = Bundle().apply {
            when (method) {
                PolarisProxyContract.METHOD_IS_CONNECTED -> {
                    putBoolean(PolarisProxyContract.RESULT_IS_CONNECTED, true)
                    putString(PolarisProxyContract.RESULT_CONNECTION_SESSION, session)
                }
                PolarisProxyContract.METHOD_ADD_GEOFENCE -> enrollments += session
                PolarisProxyContract.METHOD_FENCE_STATUSES -> putBundle(PolarisProxyContract.RESULT_FENCE_STATUSES, statuses)
            }
            putBoolean(PolarisProxyContract.RESULT_SUCCESS, true)
        }

        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?) = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }
}
