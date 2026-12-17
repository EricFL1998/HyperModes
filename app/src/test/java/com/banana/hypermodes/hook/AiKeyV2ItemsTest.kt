package com.banana.hypermodes.hook

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiKeyV2ItemsTest {
    private val nativeList = """
        [
          {"type":1,"name":"a7","function":"launch_voice_note","ico":"icon_input_voice_note","isDefault":false,"isSelected":true,"isOpenApplication":false,"singleCardMode":false},
          {"type":-1,"name":"a","function":"none","ico":"icon_input_none","isDefault":false,"isSelected":false,"isOpenApplication":false,"singleCardMode":false}
        ]
    """.trimIndent()

    @Test
    fun `injects categories before none without changing native selection`() {
        val result = inject(selectedKind = null)
        assertEquals(
            listOf("launch_voice_note", "hypermodes_mode", "hypermodes_automation", "none"),
            result.map { it.function() }
        )
        assertTrue(result.first { it.function() == "launch_voice_note" }.selected())
        assertFalse(result.first { it.function() == "hypermodes_mode" }.selected())
        assertFalse(result.first { it.function() == "hypermodes_automation" }.selected())
        assertEquals("模式", result.first { it.function() == "hypermodes_mode" }.text("name"))
        assertEquals("自动化", result.first { it.function() == "hypermodes_automation" }.text("name"))
    }

    @Test
    fun `mode selection clears native selection and checks mode category`() {
        val result = inject(selectedKind = AiKeyV2Items.KIND_MODE)
        assertFalse(result.first { it.function() == "launch_voice_note" }.selected())
        assertTrue(result.first { it.function() == "hypermodes_mode" }.selected())
        assertFalse(result.first { it.function() == "hypermodes_automation" }.selected())
    }

    @Test
    fun `automation selection clears native selection and checks automation category`() {
        val result = inject(selectedKind = AiKeyV2Items.KIND_AUTOMATION)
        assertFalse(result.first { it.function() == "launch_voice_note" }.selected())
        assertFalse(result.first { it.function() == "hypermodes_mode" }.selected())
        assertTrue(result.first { it.function() == "hypermodes_automation" }.selected())
    }

    private fun inject(selectedKind: String?): List<JsonObject> {
        val json = AiKeyV2Items.inject(
            nativeList,
            selectedKind,
            modeLabel = "模式",
            automationLabel = "自动化"
        )
        return (Json.parseToJsonElement(json) as JsonArray).map { it as JsonObject }
    }

    private fun JsonObject.function(): String? = text("function")

    private fun JsonObject.text(key: String): String? =
        (get(key) as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.selected(): Boolean =
        (get("isSelected") as? JsonPrimitive)?.booleanOrNull == true
}
