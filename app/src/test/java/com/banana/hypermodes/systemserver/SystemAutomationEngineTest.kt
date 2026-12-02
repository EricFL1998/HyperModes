package com.banana.hypermodes.systemserver

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.IInterface
import android.os.Looper
import android.provider.Settings
import androidx.compose.ui.graphics.Color
import com.banana.hypermodes.automation.AutomationBlock
import com.banana.hypermodes.automation.AutomationStore
import com.banana.hypermodes.automation.BlockParameter
import com.banana.hypermodes.automation.BlockType
import com.banana.hypermodes.automation.SavedAutomation
import com.banana.hypermodes.systemserver.executor.SystemOpsExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowServiceManager
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class SystemAutomationEngineTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val engine = SystemAutomationEngine(context)

    @After
    fun shutDownEngine() {
        engine.shutdown()
    }

    @Test
    fun `power broadcast can also activate a saved intent trigger`() {
        Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0)
        val trigger = block(
            BlockType.TriggerIntent,
            listOf(BlockParameter.StringParam("action", "Action", Intent.ACTION_POWER_CONNECTED)),
            children = listOf(autoRotate(true))
        )
        start(SavedAutomation(name = "Power Connected", blocks = listOf(trigger)))

        sendBroadcast(Intent.ACTION_POWER_CONNECTED)

        awaitRotation(1)
    }

    @Test
    fun `battery threshold reacts to battery changes without a time tick`() {
        Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 2)
        val battery = context.getSystemService(BatteryManager::class.java)
        val shadow = shadowOf(battery)
        shadow.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, 40)
        start(
            SavedAutomation(name = "Above half", blocks = listOf(batteryTrigger("高于", true))),
            SavedAutomation(name = "Below half", blocks = listOf(batteryTrigger("低于", false)))
        )
        // Observing the second rule's effect ensures the initial evaluation already saw 40%.
        awaitRotation(0)
        shadow.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, 60)

        sendBroadcast(Intent.ACTION_BATTERY_CHANGED)

        awaitRotation(1)
    }

    @Test
    fun `suspend and resume actions only change the packages in each block`() {
        val requests = CopyOnWriteArrayList<Pair<List<String>, Boolean>>()
        setPackageManager { packages, suspended ->
            requests.add(packages to suspended)
            emptyArray()
        }
        Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0)
        val action = "com.banana.hypermodes.test.SUSPEND"
        val first = "com.example.first"
        val second = "com.example.second"
        val trigger = block(
            BlockType.TriggerIntent,
            listOf(BlockParameter.StringParam("action", "Action", action)),
            children = listOf(
                appSuspension(BlockType.SuspendApps, first),
                appSuspension(BlockType.SuspendApps, second),
                appSuspension(BlockType.UnsuspendApps, first),
                autoRotate(true)
            )
        )
        start(SavedAutomation(name = "Suspend and resume apps", blocks = listOf(trigger)))

        sendBroadcast(action)

        awaitRotation(1)
        assertEquals(listOf(listOf(first) to true, listOf(second) to true, listOf(first) to false), requests)
    }

    @Test
    fun `package manager rejections make the operation fail`() {
        val deniedPackage = "com.example.denied"
        setPackageManager { packages, _ -> packages.filter { it == deniedPackage }.toTypedArray() }

        assertFalse(SystemOpsExecutor(context).setAppsSuspended(listOf("com.example.accepted", deniedPackage), true))
    }

    private fun start(vararg automations: SavedAutomation) {
        assertTrue(AutomationStore.save(context, automations.toList()))
        engine.init()
    }

    private fun sendBroadcast(action: String) {
        context.sendBroadcast(Intent(action))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun awaitRotation(expected: Int) = runBlocking {
        fun getRotation() = Settings.System.getInt(
            context.contentResolver, Settings.System.ACCELEROMETER_ROTATION
        )
        withTimeoutOrNull(5_000) {
            while (getRotation() != expected) delay(10)
        }
        assertEquals(expected, getRotation())
    }

    private fun batteryTrigger(operator: String, enabled: Boolean) = block(
        BlockType.TriggerBattery,
        listOf(
            BlockParameter.ChoiceParam("operator", "Operator", operator, listOf("高于", "低于")),
            BlockParameter.IntParam("level", "Level", 50, 0, 100)
        ),
        children = listOf(autoRotate(enabled))
    )

    private fun autoRotate(enabled: Boolean) = block(
        BlockType.ToggleAutoRotate,
        listOf(BlockParameter.ChoiceParam("state", "State", if (enabled) "开启" else "关闭", listOf("开启", "关闭")))
    )

    private fun appSuspension(type: BlockType, packageName: String) = block(
        type,
        listOf(BlockParameter.StringParam("packages", "Packages", packageName))
    )

    private fun setPackageManager(request: (List<String>, Boolean) -> Array<String>) {
        val serviceInterface = Class.forName("android.content.pm.IPackageManager")
            .asSubclass(IInterface::class.java)
        val service = Proxy.newProxyInstance(serviceInterface.classLoader, arrayOf(serviceInterface)) { _, method, args ->
            when (method.name) {
                "setPackagesSuspendedAsUser" -> {
                    val packages = (args[0] as Array<*>).map { it as String }
                    request(packages, args[1] as Boolean)
                }
                else -> null
            }
        } as IInterface
        ShadowServiceManager.addBinderService("package", serviceInterface, service)
    }

    private fun block(
        type: BlockType,
        parameters: List<BlockParameter>,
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
}
