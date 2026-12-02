package com.banana.hypermodes.ui

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class NfcDispatchManifestTest {
    @Test
    fun `tag dispatch only resolves to an activity protected by the platform permission`() {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.packageManager
        val dispatch = Intent(NfcAdapter.ACTION_TAG_DISCOVERED)
            .setPackage(context.packageName)
            .addCategory(Intent.CATEGORY_DEFAULT)

        val activities = manager.queryIntentActivities(dispatch, PackageManager.ResolveInfoFlags.of(0))
        val activity = activities.single().activityInfo
        assertEquals(ComponentName(context, NfcDispatchActivity::class.java).className, activity.name)
        assertEquals("android.permission.DISPATCH_NFC_MESSAGE", activity.permission)
    }
}
