package com.banana.hypermodes.hook

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.banana.hypermodes.protocol.Protocol
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class DeskClockBroadcastTest {
    @Test
    @Suppress("DEPRECATION")
    fun `verified sender must be system or platform-signed Clock at matching UID`() {
        val context = mock(Context::class.java)
        val packageManager = mock(PackageManager::class.java)
        `when`(context.packageManager).thenReturn(packageManager)
        val clock = ApplicationInfo().apply {
            uid = 10123
            flags = ApplicationInfo.FLAG_SYSTEM
        }
        `when`(packageManager.getApplicationInfo(Protocol.TARGET_PACKAGE, 0)).thenReturn(clock)
        `when`(packageManager.checkSignatures(Protocol.FRAMEWORK_PACKAGE, Protocol.TARGET_PACKAGE))
            .thenReturn(PackageManager.SIGNATURE_NO_MATCH)

        assertTrue(isFromDeskClock(context, Protocol.TARGET_PACKAGE, 10123))
        assertFalse(isFromDeskClock(context, Protocol.TARGET_PACKAGE, 10124))
        assertFalse(isFromDeskClock(context, "com.example.other", 10123))
        assertFalse(isFromDeskClock(context, null, -1))

        clock.flags = ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
        assertTrue(isFromDeskClock(context, Protocol.TARGET_PACKAGE, 10123))

        clock.flags = 0
        assertFalse(isFromDeskClock(context, Protocol.TARGET_PACKAGE, 10123))

        `when`(packageManager.checkSignatures(Protocol.FRAMEWORK_PACKAGE, Protocol.TARGET_PACKAGE))
            .thenReturn(PackageManager.SIGNATURE_MATCH)
        assertTrue(isFromDeskClock(context, Protocol.TARGET_PACKAGE, 10123))
        assertFalse(isFromDeskClock(context, Protocol.TARGET_PACKAGE, 10124))
        assertFalse(isFromDeskClock(context, "com.example.other", 10123))

        `when`(packageManager.getApplicationInfo(Protocol.TARGET_PACKAGE, 0))
            .thenThrow(PackageManager.NameNotFoundException())
        assertFalse(isFromDeskClock(context, Protocol.TARGET_PACKAGE, 10123))
    }
}
