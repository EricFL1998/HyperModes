package com.banana.hypermodes.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class WallpaperPreviewStyleTest {
    @Test
    fun `resizing only the clock counts as a new lockscreen style`() {
        val original = """{"clockInfo":{"templateId":"all_in_one","style":4,"timeWidth":312.47897,"timeHeight":602.1877}}"""
        val resized = """{"clockInfo":{"templateId":"all_in_one","style":4,"timeWidth":276.04648,"timeHeight":579.4173}}"""

        assertFalse(sameLockscreenJson(original, resized))
    }

    @Test
    fun `switching the font at the same clock size counts as a new style`() {
        val original = """{"clockInfo":{"templateId":"all_in_one","timeWidth":312,"fontStyle":1}}"""
        val changedFont = """{"clockInfo":{"templateId":"all_in_one","timeWidth":312,"fontStyle":2}}"""

        assertFalse(sameLockscreenJson(original, changedFont))
    }

    @Test
    fun `editor bookkeeping and field order do not change the saved style`() {
        val original = """{"clockInfo":{"templateId":"all_in_one","style":4,"timeWidth":312}}"""
        val editor = """{"lastUpdate":1,"lockscreenInfo":{"clockInfo":{"timeWidth":312,"style":4,"templateId":"all_in_one"}}}"""

        assertTrue(sameLockscreenJson(original, editor))
    }
}
