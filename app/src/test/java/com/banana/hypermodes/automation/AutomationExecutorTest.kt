package com.banana.hypermodes.automation

import android.app.ActivityManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ContentProvider
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.os.BatteryManager
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowProcess
import java.time.Clock
import java.time.ZoneOffset
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AutomationExecutorTest {

    private val executor = AutomationExecutor(RuntimeEnvironment.getApplication())

    @Test
    fun `trigger children and subsequent blocks share the execution budget`() = runBlocking {
        val comment = block(BlockType.Comment)
        val trigger = block(BlockType.TriggerAlarm, children = listOf(comment))

        assertFalse(executor.execute(listOf(trigger, comment), maxSteps = 2, event = AutomationEvent.Alarm).success)
        assertTrue(executor.execute(listOf(trigger, comment), maxSteps = 3, event = AutomationEvent.Alarm).success)
    }

    @Test
    fun `boolean conditions count each child against the execution budget`() = runBlocking {
        val and = block(BlockType.AndCondition, children = listOf(block(BlockType.CheckAirplaneState)))

        assertFalse(executor.execute(listOf(and), maxSteps = 1).success)
        assertTrue(executor.execute(listOf(and), maxSteps = 2).success)
    }

    @Test
    fun `condition slots reject action blocks before running them`() = runBlocking {
        val action = sendIntentBlock("com.example.receiver")
        val app = RuntimeEnvironment.getApplication()

        for (type in listOf(BlockType.IfCondition, BlockType.AndCondition, BlockType.OrCondition)) {
            val result = executor.execute(listOf(block(type, children = listOf(action))))

            assertFalse(type.id, result.success)
            assertEquals(action.id, result.blockId)
            assertTrue(shadowOf(app).broadcastIntents.isEmpty())
        }
    }

    @Test
    fun `empty logical groups report the incomplete condition`() = runBlocking {
        for (type in listOf(BlockType.AndCondition, BlockType.OrCondition)) {
            val group = block(type)
            val result = executor.execute(listOf(block(BlockType.IfCondition, children = listOf(group))))

            assertFalse(type.id, result.success)
            assertEquals(group.id, result.blockId)
        }
    }

    @Test
    fun `nested if runs only the branch selected by its logical condition`() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val check = block(BlockType.CheckAirplaneState)
        val condition = block(BlockType.AndCondition, children = listOf(check))
        val thenAction = sendIntentBlock("com.example.receiver", action = "com.example.THEN")
        val elseAction = sendIntentBlock("com.example.receiver", action = "com.example.ELSE")
        val flow = block(BlockType.IfCondition, children = listOf(condition, thenAction))
            .copy(elseChildren = listOf(elseAction))

        Settings.Global.putInt(app.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 1)
        assertTrue(executor.execute(listOf(flow)).success)
        Settings.Global.putInt(app.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0)
        assertTrue(executor.execute(listOf(flow)).success)

        assertEquals(listOf("com.example.THEN", "com.example.ELSE"), shadowOf(app).broadcastIntents.map { it.action })
    }

    @Test
    fun `repeat failures identify the unsuccessful nested action`() = runBlocking {
        val openApp = block(BlockType.OpenApp)
        val result = executor.execute(listOf(block(BlockType.RepeatCount, children = listOf(openApp))))

        assertFalse(result.success)
        assertEquals(openApp.id, result.blockId)
    }

    @Test
    fun `unexpected platform exceptions produce a failed block result`() = runBlocking {
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getSystemService(name: String): Any? {
                if (name == Context.AUDIO_SERVICE) throw SecurityException("No volume access")
                return super.getSystemService(name)
            }
        }
        val volume = block(BlockType.AdjustVolume)
        val result = AutomationExecutor(context).execute(listOf(volume, sendIntentBlock("com.example.receiver")))

        assertFalse(result.success)
        assertEquals(volume.id, result.blockId)
        assertTrue(shadowOf(RuntimeEnvironment.getApplication()).broadcastIntents.isEmpty())
    }

    @Test
    fun `cancellation still propagates to the caller`() {
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getSystemService(name: String): Any? {
                if (name == Context.AUDIO_SERVICE) throw CancellationException("Cancelled while querying audio")
                return super.getSystemService(name)
            }
        }

        assertThrows(CancellationException::class.java) {
            runBlocking { AutomationExecutor(context).execute(listOf(block(BlockType.AdjustVolume))) }
        }
    }

    @Test
    fun `dark mode fails when the required apply flag cannot be written`() = runBlocking {
        val ops = mock(AutomationSystemOps::class.java) { call ->
            call.method.name == "writeSetting" && call.getArgument<String>(1) == "dark_mode_enable"
        }
        val darkMode = block(BlockType.SetDarkMode)
        val result = AutomationExecutor(RuntimeEnvironment.getApplication(), ops).execute(listOf(darkMode))

        assertFalse(result.success)
        assertEquals(darkMode.id, result.blockId)
    }

    @Test
    fun `grayscale fails when the required daltonizer mode cannot be written`() = runBlocking {
        val ops = mock(AutomationSystemOps::class.java) { call ->
            call.method.name == "writeSetting" && call.getArgument<String>(1) == "accessibility_display_daltonizer_enabled"
        }
        val grayscale = block(BlockType.SetGrayscale)
        val result = AutomationExecutor(RuntimeEnvironment.getApplication(), ops).execute(listOf(grayscale))

        assertFalse(result.success)
        assertEquals(grayscale.id, result.blockId)
    }

    @Test
    fun `brightness percentages are bounded before converting to hardware values`() = runBlocking {
        val ops = mock(AutomationSystemOps::class.java) { call ->
            call.method.name == "writeSetting" && call.getArgument<String>(2) == "255"
        }
        val brightness = block(BlockType.AdjustBrightness, listOf(BlockParameter.IntParam("level", "Level", 10_000_000)))

        assertTrue(AutomationExecutor(RuntimeEnvironment.getApplication(), ops).execute(listOf(brightness)).success)
    }

    @Test
    fun `time triggers require a configured start`() = runBlocking {
        val trigger = block(BlockType.TriggerTime, defaultParametersFor(BlockType.TriggerTime))

        assertFalse(executor.evaluateTriggerState(listOf(trigger)).matches)
    }

    @Test
    fun `time trigger with only a start matches the scheduled minute while saved ranges retain their end`() = runBlocking {
        val now = Calendar.getInstance().apply {
            clear()
            set(2026, Calendar.DECEMBER, 2, 12, 0)
        }
        val executor = AutomationExecutor(RuntimeEnvironment.getApplication(), null, Clock.fixed(now.toInstant(), ZoneOffset.UTC))
        val due = BlockParameter.StringParam("start", "Start", "12:00")
        val past = BlockParameter.StringParam("start", "Start", "11:45")
        val end = BlockParameter.StringParam("end", "End", "12:15")

        assertTrue(executor.evaluateTriggerState(listOf(block(BlockType.TriggerTime, listOf(due)))).matches)
        assertTrue(executor.evaluateTriggerState(listOf(block(BlockType.TriggerTime, listOf(past, end)))).matches)
        assertFalse(executor.evaluateTriggerState(listOf(block(BlockType.TriggerTime, listOf(past)))).matches)
    }

    @Test
    fun `bluetooth trigger matches a picked device by MAC and retains old name matches`() = runBlocking {
        val adapter = RuntimeEnvironment.getApplication().getSystemService(BluetoothManager::class.java).adapter
        val device = adapter.getRemoteDevice("10:20:30:40:50:60")
        shadowOf(device).setName("Renamed headphones")
        shadowOf(device).setConnected(BluetoothDevice.TRANSPORT_LE, true)
        shadowOf(adapter).setBondedDevices(setOf(device))

        for (target in listOf("Old name|10:20:30:40:50:60", "10:20:30:40:50:60", "Renamed headphones")) {
            val trigger = block(BlockType.TriggerBluetooth, listOf(BlockParameter.StringParam("device", "Device", target)))

            assertTrue(target, executor.evaluateTriggerState(listOf(trigger)).matches)
        }
    }

    @Test
    fun `app triggers accept any legacy picker selection as foreground`() = runBlocking {
        val manager = RuntimeEnvironment.getApplication().getSystemService(ActivityManager::class.java)
        val process = ActivityManager.RunningAppProcessInfo("com.example.reader", 123, arrayOf("com.example.reader"))
            .apply { importance = ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND }
        shadowOf(manager).setProcesses(listOf(process))
        val packages = BlockParameter.StringParam("package", "App", "com.example.notes, com.example.reader")

        assertTrue(executor.evaluateTriggerState(listOf(block(BlockType.TriggerApp, listOf(packages)))).matches)
    }

    @Test
    fun `unsupported battery capacity does not satisfy a low battery trigger`() = runBlocking {
        val battery = RuntimeEnvironment.getApplication().getSystemService(BatteryManager::class.java)
        shadowOf(battery).setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, Int.MIN_VALUE)
        val parameters = defaultParametersFor(BlockType.TriggerBattery)

        assertFalse(executor.evaluateTriggerState(listOf(block(BlockType.TriggerBattery, parameters))).matches)
    }

    @Test
    fun `each overlapping execution keeps its own trigger event`() = runBlocking {
        val trigger = block(
            BlockType.TriggerIntent,
            parameters = listOf(BlockParameter.StringParam("action", "Action", "com.example.FIRST")),
            children = listOf(block(BlockType.OpenApp))
        )
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            executor.execute(listOf(block(BlockType.Wait), trigger), event = AutomationEvent.IntentReceived("com.example.FIRST"))
        }
        val second = executor.execute(listOf(trigger), event = AutomationEvent.IntentReceived("com.example.SECOND"))

        assertTrue(second.success)
        assertFalse(first.await().success)
    }

    @Test
    fun `system automation cannot send a generic broadcast when the app bridge is unavailable`() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val unavailableExecutor = systemExecutor(null)
        val originalUid = Process.myUid()
        ShadowProcess.setUid(Process.SYSTEM_UID)
        try {
            val result = unavailableExecutor.execute(listOf(sendIntentBlock("com.example.receiver")))

            assertTrue(shadowOf(app).broadcastIntents.isEmpty())
            assertFalse(result.success)
        } finally {
            ShadowProcess.setUid(originalUid)
        }
    }

    @Test
    fun `system sends the generic action and target package through the app bridge`() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val bridge = mock(ContentProvider::class.java)
        `when`(bridge.call(eq("send_broadcast"), eq("com.example.RECEIVE"), any(Bundle::class.java)))
            .thenAnswer { call ->
                val requestedPackage = call.getArgument<Bundle>(2).getString("target_package")
                Bundle().apply { putBoolean("submitted", requestedPackage == "com.example.receiver") }
            }
        ShadowContentResolver.registerProviderInternal(AUTHORITY, bridge)
        val bridgeExecutor = systemExecutor(ProviderInfo().apply { packageName = app.packageName })
        val originalUid = Process.myUid()
        ShadowProcess.setUid(Process.SYSTEM_UID)
        try {
            val result = bridgeExecutor.execute(listOf(sendIntentBlock("com.example.receiver")))

            assertTrue(result.success)
            assertTrue(shadowOf(app).broadcastIntents.isEmpty())
        } finally {
            ShadowProcess.setUid(originalUid)
        }
    }

    @Test
    fun `app automation retains the configured broadcast package when present`() = runBlocking {
        val app = RuntimeEnvironment.getApplication()

        assertTrue(executor.execute(listOf(sendIntentBlock("com.example.receiver"))).success)
        assertTrue(executor.execute(listOf(sendIntentBlock(""))).success)

        val broadcasts = shadowOf(app).broadcastIntents
        assertEquals(listOf("com.example.RECEIVE", "com.example.RECEIVE"), broadcasts.map { it.action })
        assertEquals(listOf("com.example.receiver", null), broadcasts.map { it.`package` })
    }

    @Test
    fun `generic intent blocks cannot send HyperModes protocol actions`() = runBlocking {
        val result = executor.execute(
            listOf(sendIntentBlock("com.example.receiver", action = "com.banana.hypermodes.INTERNAL_TEST"))
        )

        assertFalse(result.success)
        assertTrue(shadowOf(RuntimeEnvironment.getApplication()).broadcastIntents.isEmpty())
    }

    // Robolectric doesn't implement the ComponentInfoFlags overload of resolveContentProvider.
    private fun systemExecutor(provider: ProviderInfo?): AutomationExecutor {
        val manager = mock(PackageManager::class.java) { call ->
            if (call.method.name == "resolveContentProvider" && call.getArgument<String>(0) == AUTHORITY) {
                provider
            } else {
                null
            }
        }
        val systemContext = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getPackageManager() = manager
        }
        return AutomationExecutor(systemContext)
    }

    private fun sendIntentBlock(targetPackage: String, action: String = "com.example.RECEIVE") = block(
        BlockType.SendIntent,
        parameters = listOf(
            BlockParameter.StringParam("action", "Action", action),
            BlockParameter.StringParam("packageName", "Package", targetPackage)
        )
    )

    private fun block(
        type: BlockType,
        parameters: List<BlockParameter> = emptyList(),
        children: List<AutomationBlock> = emptyList()
    ) = AutomationBlock(
        id = type.id,
        type = type,
        label = type.id,
        icon = "",
        iconColor = Color.Black,
        parameters = parameters,
        children = children
    )

    companion object {
        private const val AUTHORITY = "com.banana.hypermodes.provider.automation-intent"
    }
}
