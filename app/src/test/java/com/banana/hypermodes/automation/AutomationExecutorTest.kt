package com.banana.hypermodes.automation

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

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
}
