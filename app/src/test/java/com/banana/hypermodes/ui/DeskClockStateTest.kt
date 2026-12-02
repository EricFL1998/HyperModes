package com.banana.hypermodes.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.banana.hypermodes.protocol.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class DeskClockStateTest {
    private class RecordingContext : ContextWrapper(RuntimeEnvironment.getApplication()) {
        var request: Intent? = null

        override fun sendBroadcast(intent: Intent) {
            request = intent
        }

        override fun sendOrderedBroadcast(
            intent: Intent,
            receiverPermission: String?,
            resultReceiver: BroadcastReceiver?,
            scheduler: Handler?,
            initialCode: Int,
            initialData: String?,
            initialExtras: Bundle?
        ) {
            request = intent
            baseContext.sendOrderedBroadcast(
                Intent(intent).setPackage(packageName), receiverPermission, resultReceiver,
                scheduler, initialCode, initialData, initialExtras
            )
        }
    }

    @Test
    fun `package targeted query persists the native schedule through its private reply`() {
        val context = RecordingContext()
        val nativeClock = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                setResult(Activity.RESULT_OK, null, Bundle().apply {
                    putInt(Protocol.EXTRA_SLEEP_HOUR, 22)
                    putInt(Protocol.EXTRA_SLEEP_MIN, 30)
                    putInt(Protocol.EXTRA_WAKE_HOUR, 7)
                    putInt(Protocol.EXTRA_WAKE_MIN, 40)
                    putBoolean(Protocol.EXTRA_WAKE_ENABLED, true)
                    putInt(Protocol.EXTRA_REPEAT_DAYS, 31)
                    putBoolean(Protocol.EXTRA_BEDTIME_CONFIGURED, true)
                })
            }
        }
        context.registerReceiver(nativeClock, IntentFilter(Protocol.ACTION_QUERY_SCHEDULE), Context.RECEIVER_EXPORTED)

        DeskClockState.sendCommand(context, Protocol.ACTION_QUERY_SCHEDULE)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(Protocol.TARGET_PACKAGE, context.request?.`package`)
        assertEquals(40, DeskClockState.schedule?.endMinute)
        assertEquals(31, DeskClockState.schedule?.repeatDays)
        assertTrue(DeskClockState.wakeEnabled)
    }
}
