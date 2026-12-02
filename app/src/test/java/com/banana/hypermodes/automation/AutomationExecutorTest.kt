package com.banana.hypermodes.automation

import android.content.ContentProvider
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.os.Bundle
import android.os.Process
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        val and = block(BlockType.AndCondition, children = listOf(block(BlockType.Comment)))

        assertFalse(executor.execute(listOf(and), maxSteps = 1).success)
        assertTrue(executor.execute(listOf(and), maxSteps = 2).success)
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
