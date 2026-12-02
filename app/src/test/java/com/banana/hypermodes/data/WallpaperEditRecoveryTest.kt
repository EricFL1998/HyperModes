package com.banana.hypermodes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class WallpaperEditRecoveryTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `new process retries the same baseline until restoration succeeds`() {
        val file = File(folder.root, "edit")
        val id = "snapshot-72a9a70c-7e26-4af5-9c7f-1fe9f226f05a"
        val original = WallpaperEditRecovery(file)
        assertTrue(original.begin(id))
        assertFalse(original.recover({ _, _ -> error("Session is still active") }) {})

        val restarted = WallpaperEditRecovery(file)
        assertTrue(restarted.recover({ pending, done ->
            assertEquals(id, pending)
            done(false)
        }) { assertFalse(it) })
        assertEquals(id, restarted.pendingId())
        assertFalse(restarted.begin("snapshot-9c78b06a-720a-48a1-ad55-a42d855fc270"))

        assertTrue(restarted.recover({ pending, done ->
            assertEquals(id, pending)
            done(true)
        }) { assertTrue(it) })
        assertNull(WallpaperEditRecovery(file).pendingId())
    }
}
