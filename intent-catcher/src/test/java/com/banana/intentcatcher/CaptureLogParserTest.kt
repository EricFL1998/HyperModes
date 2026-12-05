package com.banana.intentcatcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureLogParserTest {
    @Test
    fun `structured activity event preserves action and full data URI`() {
        val parser = CaptureLogParser("com.android.settings")
        val item = checkNotNull(parser.parse(
            "12-05 10:53:05.625 I/wm_create_activity(  638): " +
                "[0,28977446,39,com.android.settings/.homepage.SettingsHomepageActivity," +
                "android.settings.SETTINGS,NULL,content://settings/example,a,268435456]"
        ))

        assertEquals("START_ACTIVITY", item.method)
        assertEquals("android.settings.SETTINGS", item.action)
        assertEquals("com.android.settings/.homepage.SettingsHomepageActivity", item.component)
        assertEquals("content://settings/example,a", item.data)
    }

    @Test
    fun `cold bound service in a system app is recognized from the events buffer`() {
        val parser = CaptureLogParser("com.android.systemui")
        val line = "12-05 10:52:55.896 I/am_proc_start(  638): [0,899,10121,com.android.systemui," +
            "bound-service,{com.android.systemui/com.android.systemui.wallpapers.GradientColorWallpaper}]"
        val item = checkNotNull(parser.parse(line))

        assertEquals("BIND_SERVICE", item.method)
        assertEquals("com.android.systemui/com.android.systemui.wallpapers.GradientColorWallpaper", item.component)
        assertEquals("", item.action)
        assertNull(CaptureLogParser("android").parse(line))
    }

    @Test
    fun `android package does not match unrelated package names or framework actions`() {
        val parser = CaptureLogParser("android")
        assertFalse(parser.matchesPackage("START u0 {act=android.intent.action.MAIN cmp=com.android.settings/.Settings}"))
        assertTrue(parser.matchesPackage("START u0 {act=android.intent.action.MAIN cmp=android/.ResolverActivity}"))
        assertTrue(CaptureLogParser("com.example.app").matchesPackage("sendBroadcast Intent { act=com.example.app.OPEN }"))
    }

    @Test
    fun `text service and broadcast logs keep their explicit intent fields`() {
        val parser = CaptureLogParser("com.example.app")
        val service = checkNotNull(parser.parse("Starting service Intent { act=com.example.OPEN " +
            "dat=content://example/test cmp=com.example.app/.Service }"))
        val broadcast = checkNotNull(parser.parse("Broadcast: Intent { act=com.example.UPDATE cmp=com.example.app/.Receiver }"))
        val explicit = checkNotNull(parser.parse("Broadcast: Intent { cmp=com.example.app/.Receiver }"))

        assertEquals("com.example.OPEN", service.action)
        assertEquals("content://example/test", service.data)
        assertEquals("com.example.app/.Receiver", broadcast.component)
        assertEquals("", explicit.action)
    }

    @Test
    fun `only matching intent operations are candidates for coalescing`() {
        val parser = CaptureLogParser("com.android.settings")
        val fallback = checkNotNull(parser.parse("12-05 10:53:05.625 I/wm_new_intent(  638): " +
            "[0,28977446,39,com.android.settings/.Settings,android.settings.SETTINGS,NULL,NULL,268435456]"))
        val text = checkNotNull(parser.parse("START u0 {act=android.settings.SETTINGS " +
            "cmp=com.android.settings/com.android.settings.Settings (has extras)}"))
        val otherAction = parser.parse("START u0 {act=android.settings.WIFI_SETTINGS cmp=com.android.settings/.Settings}")

        assertNotNull(otherAction)
        assertTrue(fallback.isSameOperation(text))
        assertFalse(fallback.isSameOperation(checkNotNull(otherAction)))
        assertTrue(text.score > fallback.score)
    }
}
