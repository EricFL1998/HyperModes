package com.banana.hypermodes.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManagerTest {
    @Test
    fun `selects highest eligible OS4 release and the installable APK`() {
        val result = UpdateManager.selectUpdate(
            """[
                {"tag_name":"v9.9.9","html_url":"https://github.com/EricFL1998/HyperModes/releases/tag/v9.9.9"},
                {"tag_name":"os4-4.0","draft":true},
                {"tag_name":"os4-4.1","prerelease":true},
                {"tag_name":"os4-3.2","html_url":"https://github.com/EricFL1998/HyperModes/releases/tag/os4-3.2"},
                {"tag_name":"os4-3.2.1","html_url":"https://github.com/EricFL1998/HyperModes/releases/tag/os4-3.2.1",
                 "body":"First line\n\"second\"", "assets":[
                    {"name":"HyperModes-3.2.1-release-unsigned.apk","browser_download_url":"https://github.com/EricFL1998/HyperModes/releases/download/os4-3.2.1/HyperModes-3.2.1-release-unsigned.apk"},
                    {"name":"HyperModes-3.2.1-debug.apk","browser_download_url":"https://github.com/EricFL1998/HyperModes/releases/download/os4-3.2.1/HyperModes-3.2.1-debug.apk"}
                 ]}
            ]""",
            "3.1"
        )

        assertEquals("3.2.1", result?.tag)
        assertEquals("First line\n\"second\"", result?.changelog)
        assertEquals(
            "https://github.com/EricFL1998/HyperModes/releases/download/os4-3.2.1/HyperModes-3.2.1-debug.apk",
            result?.url
        )
    }

    @Test
    fun `ignores non OS4 malformed and non newer versions`() {
        assertNull(UpdateManager.selectUpdate(
            """[
                {"tag_name":"v9.0","html_url":"https://github.com/EricFL1998/HyperModes/releases/tag/v9.0"},
                {"tag_name":"os4-9.test.1","html_url":"https://github.com/EricFL1998/HyperModes/releases/tag/os4-9.test.1"},
                {"tag_name":"os4-3.2.0","html_url":"https://github.com/EricFL1998/HyperModes/releases/tag/os4-3.2.0"}
            ]""",
            "3.2"
        ))
    }

    @Test
    fun `stable versions sort after betas with the same numeric version`() {
        assertTrue(UpdateManager.isNewer("os4-3.2", "3.2-beta2"))
        assertTrue(UpdateManager.isNewer("os4-3.2-beta10", "3.2-beta2"))
        assertFalse(UpdateManager.isNewer("os4-3.2-beta2", "3.2"))
    }

    @Test
    fun `prefers the regular APK when a debug variant also exists`() {
        val result = UpdateManager.selectUpdate(
            """[{"tag_name":"os4-3.3", "assets":[
                {"name":"HyperModes-3.3-debug.apk","browser_download_url":"https://github.com/EricFL1998/HyperModes/releases/download/os4-3.3/HyperModes-3.3-debug.apk"},
                {"name":"HyperModes-3.3.apk","browser_download_url":"https://github.com/EricFL1998/HyperModes/releases/download/os4-3.3/HyperModes-3.3.apk"}
            ]}]""", "3.2"
        )

        assertEquals(
            "https://github.com/EricFL1998/HyperModes/releases/download/os4-3.3/HyperModes-3.3.apk",
            result?.url
        )
    }

    @Test
    fun `selects the HyperModes APK from a joint release`() {
        val result = UpdateManager.selectUpdate(
            """[{"tag_name":"os4-4.0.0", "assets":[
                {"name":"IntentCatcher-2.0.0.apk","browser_download_url":"https://github.com/EricFL1998/HyperModes/releases/download/os4-4.0.0/IntentCatcher-2.0.0.apk"},
                {"name":"os4-4.0.0.apk","browser_download_url":"https://github.com/EricFL1998/HyperModes/releases/download/os4-4.0.0/os4-4.0.0.apk"}
            ]}]""", "3.2.1"
        )

        assertEquals(
            "https://github.com/EricFL1998/HyperModes/releases/download/os4-4.0.0/os4-4.0.0.apk",
            result?.url
        )
    }
}
