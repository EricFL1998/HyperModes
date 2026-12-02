package com.banana.hypermodes.data

import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.os.ResultReceiver
import com.banana.hypermodes.protocol.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class WallpaperSnapshotBridgeTest {

    private class RecordingContext(private val rejectBroadcasts: Boolean = false) :
        ContextWrapper(RuntimeEnvironment.getApplication()) {
        val sent = mutableListOf<Intent>()

        override fun sendBroadcast(intent: Intent) {
            sent.add(intent)
            if (rejectBroadcasts) throw SecurityException("Broadcast rejected")
        }
    }

    @Test
    fun `prepare of two wallpapers reports two immediate failures as one result`() {
        val context = RecordingContext(rejectBroadcasts = true)
        val results = mutableListOf<Boolean>()
        val set = WallpaperSet(lock = WallpaperItem(which = 2), desktop = WallpaperItem(which = 1))

        WallpaperSnapshotBridge.prepareEditSet(context, set, which = 2, onDone = { results.add(it) })
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(2, context.sent.size)
        assertEquals(listOf(false), results)
    }

    @Test
    fun `captures of the same mode use independent snapshots and timeout ignores late files`() {
        val context = RecordingContext()
        val results = mutableListOf<WallpaperSet?>()
        repeat(2) { WallpaperSnapshotBridge.capture(context, "same-mode", onResult = { results.add(it) }) }
        val first = context.sent.first()
        val firstId = first.getStringExtra(Protocol.EXTRA_MODE_ID)!!
        assertNotEquals(firstId, context.sent.last().getStringExtra(Protocol.EXTRA_MODE_ID))
        val shadowLooper = shadowOf(Looper.getMainLooper())
        shadowLooper.idleFor(5, TimeUnit.SECONDS)
        val resultReceiver = first.getParcelableExtra(Protocol.EXTRA_RESULT_RECEIVER, ResultReceiver::class.java)!!

        resultReceiver.send(0, Bundle().apply { putByteArray(Protocol.EXTRA_LOCK_IMAGE_BYTES, byteArrayOf(1)) })
        shadowLooper.idle()

        assertEquals(listOf<WallpaperSet?>(null, null), results)
        assertFalse(File(context.filesDir, "wallpapers/$firstId/lock_wallpaper.jpg").exists())
    }

    @Test
    fun `an older system bridge cannot authorize staging without a recorded baseline`() {
        val context = RecordingContext()
        val results = mutableListOf<WallpaperSnapshotBridge.EditBaseline?>()
        WallpaperSnapshotBridge.captureForEdit(context) { results.add(it) }
        val request = context.sent.single()
        val receiver = request.getParcelableExtra(Protocol.EXTRA_RESULT_RECEIVER, ResultReceiver::class.java)!!
        receiver.send(0, Bundle().apply {
            putString(Protocol.EXTRA_LOCK_SYS_IMAGE_PATH, "/old-bridge/lock.jpg")
            putString(Protocol.EXTRA_DESKTOP_SYS_IMAGE_PATH, "/old-bridge/home.jpg")
        })
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf<WallpaperSnapshotBridge.EditBaseline?>(null), results)
    }
}
