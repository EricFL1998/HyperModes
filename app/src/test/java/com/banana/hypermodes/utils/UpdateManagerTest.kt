package com.banana.hypermodes.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateManagerTest {
    @Test
    fun `selects latest module release by version code and accepts its APK`() {
        val result = UpdateManager.selectUpdate(
            """[
                {"tag_name":"99-5.0","draft":true},
                {"tag_name":"98-5.0","prerelease":true},
                {"tag_name":"os4-8.0","assets":[${asset("os4-8.0")}]},
                {"tag_name":"23-4.0.3","body":"First line\nSecond line","assets":[${asset("23-4.0.3")}]},
                {"tag_name":"22-4.0.2","assets":[${asset("22-4.0.2")}]}
            ]""",
            currentVersionCode = 21
        )
        assertEquals("4.0.3", result?.tag)
        assertEquals("First line\nSecond line", result?.changelog)
        assertEquals("$releases/download/23-4.0.3/HyperModes.apk", result?.url)
    }

    @Test
    fun `ignores invalid or non newer version codes`() {
        assertNull(UpdateManager.selectUpdate(
            """[
                {"tag_name":"2147483648-5.0","assets":[${asset("2147483648-5.0")}]},
                {"tag_name":"21-9.9","assets":[${asset("21-9.9")}]},
                {"tag_name":"20-9.8","assets":[${asset("20-9.8")}]}
            ]""",
            currentVersionCode = 21
        ))
    }

    @Test
    fun `ignores debug unsigned and off repository assets`() {
        val assetName = "HyperModes.apk"
        val result = UpdateManager.selectUpdate(
            """[{"tag_name":"23-4.0.3","assets":[
                ${asset("23-4.0.3", "HyperModes-debug.apk")},
                ${asset("23-4.0.3", "HyperModes-unsigned.apk")},
                {"name":"$assetName","browser_download_url":"https://example.com/$assetName"},
                ${asset("23-4.0.3", assetName)}
            ]}]""",
            currentVersionCode = 21
        )
        assertEquals("$releases/download/23-4.0.3/$assetName", result?.url)
    }

    private fun asset(tag: String, name: String = "HyperModes.apk"): String =
        """{"name":"$name","browser_download_url":"$releases/download/$tag/$name"}"""

    private companion object {
        const val releases = "https://github.com/Xposed-Modules-Repo/io.github.ericfl1998.hypermodes/releases"
    }
}
