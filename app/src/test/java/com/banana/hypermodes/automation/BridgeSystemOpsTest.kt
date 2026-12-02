package com.banana.hypermodes.automation

import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import android.os.ResultReceiver
import com.banana.hypermodes.protocol.Protocol
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class BridgeSystemOpsTest {
    @Test
    fun `an operation rejected by the system reports failure`() = runBlocking {
        val bridge = BridgeSystemOps(RecordingContext { intent ->
            intent.reply?.send(Activity.RESULT_CANCELED, null)
        })

        assertFalse(bridge.writeSetting("system", "test_setting", "1"))
    }

    @Test
    fun `the executor must wait for the system reply before advancing`() = runBlocking {
        val context = RecordingContext()
        val bridge = BridgeSystemOps(context)

        val result = async(start = CoroutineStart.UNDISPATCHED) { bridge.setWifiEnabled(true) }

        assertEquals(Protocol.FRAMEWORK_PACKAGE, context.request.`package`)
        assertFalse(result.isCompleted)
        requireNotNull(context.request.reply).send(Activity.RESULT_OK, null)
        assertTrue(result.await())
    }

    private class RecordingContext(private val onRequest: (Intent) -> Unit = {}) :
        ContextWrapper(RuntimeEnvironment.getApplication()) {
        lateinit var request: Intent

        override fun sendBroadcast(intent: Intent) {
            request = intent
            onRequest(intent)
        }
    }
}

private val Intent.reply: ResultReceiver?
    get() = getParcelableExtra(Protocol.EXTRA_RESULT_RECEIVER, ResultReceiver::class.java)
