package com.banana.intentcatcher

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], manifest = Config.NONE)
class InstalledAppsTest {
    @Test
    fun `installed system app without a launcher can be selected`() {
        val context = RuntimeEnvironment.getApplication()
        val target = "com.example.systemui"
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = target
            applicationInfo = ApplicationInfo().apply {
                packageName = target
                nonLocalizedLabel = "System UI"
                flags = ApplicationInfo.FLAG_SYSTEM
            }
        })

        assertEquals(listOf(AppInfo(target, "System UI")), loadInstalledApps(context).filter { it.packageName == target })
    }
}
