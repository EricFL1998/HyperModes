package io.github.ericfl1998.hypermodes.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ActionCatalogParserTest {

    private val resolver = ResourceResolver { raw ->
        if (!raw.startsWith("@string/")) null
        else raw.removePrefix("@string/").let { name ->
            when {
                name.contains("missing") -> null
                else -> name.replace('_', ' ').uppercase()
            }
        }
    }

    private fun catalog(actions: String) = """
        <catalog schemaVersion="1" protocolVersion="1" appLabel="@string/app_label">
            $actions
        </catalog>
    """.trimIndent()

    @Test
    fun parsesTheFourWhiteNoiseActions() {
        val xml = """
            <catalog schemaVersion="1" protocolVersion="1" appLabel="@string/sdk_app_label">
                <action id="set_sound_scene" label="@string/sdk_set_sound_scene"
                    description="@string/sdk_set_sound_scene_help"
                    kind="setting" contractVersion="1">
                    <param id="scene" type="enum" label="@string/sdk_scene" default="rain">
                        <option id="rain" label="@string/sdk_rain" />
                        <option id="ocean" label="@string/sdk_ocean" />
                        <option id="wind" label="@string/sdk_wind" />
                    </param>
                </action>
                <action id="set_loop" label="@string/sdk_set_loop" kind="setting" contractVersion="1">
                    <param id="enabled" type="boolean" label="@string/sdk_loop" default="false" />
                </action>
                <action id="play_white_noise" label="@string/sdk_play_white_noise"
                    kind="command" contractVersion="1">
                    <param id="scene" type="enum" label="@string/sdk_scene" default="rain">
                        <option id="rain" label="@string/sdk_rain" />
                    </param>
                    <param id="minutes" type="integer" label="@string/sdk_play_minutes"
                        description="@string/sdk_play_minutes_help"
                        required="false" min="5" max="120" step="5" unit="@string/sdk_minute" />
                </action>
                <action id="stop_playback" label="@string/sdk_stop_playback"
                    kind="command" contractVersion="1" />
            </catalog>
        """.trimIndent()

        val result = ActionCatalogParser.parse(xml, resolver)

        assertTrue(result.usable)
        val catalog = result.catalog!!
        assertEquals("SDK APP LABEL", catalog.appLabel)
        assertEquals(4, catalog.actions.size)
        val scene = catalog.action("set_sound_scene")!!
        assertEquals(ActionKind.SETTING, scene.kind)
        assertEquals(setOf(ActionContext.MODE, ActionContext.AUTOMATION), scene.contexts)
        val sceneParam = scene.params.single()
        assertEquals(ParamType.ENUM, sceneParam.type)
        assertEquals(ParamValue.StringValue("rain"), sceneParam.defaultValue)
        assertEquals(listOf("rain", "ocean", "wind"), sceneParam.options.map { it.id })

        val loop = catalog.action("set_loop")!!.params.single()
        assertEquals(ParamValue.BooleanValue(false), loop.defaultValue)
        assertTrue(loop.required)

        val play = catalog.action("play_white_noise")!!
        val minutes = play.params.first { it.id == "minutes" }
        assertFalse(minutes.required)
        assertEquals(5, minutes.min)
        assertEquals(120, minutes.max)
        assertEquals(5, minutes.step)
        assertNull(minutes.defaultValue)
        assertEquals("SDK MINUTE", minutes.unit)

        val stop = catalog.action("stop_playback")!!
        assertTrue(stop.params.isEmpty())
    }

    @Test
    fun isolatesInvalidActionButKeepsValidOnes() {
        val result = ActionCatalogParser.parse(
            catalog(
                """
                <action id="good" label="@string/good" kind="setting" contractVersion="1" />
                <action id="bad_default" label="@string/bad" kind="setting" contractVersion="1">
                    <param id="enabled" type="boolean" label="@string/loop" default="maybe" />
                </action>
                <action id="BadId" label="@string/bad" kind="setting" contractVersion="1" />
                <action id="missing_label" label="@string/missing_thing" kind="command" contractVersion="1" />
                """
            ),
            resolver
        )

        assertTrue(result.usable)
        assertEquals(listOf("good"), result.catalog!!.actions.map { it.id })
        assertTrue(result.issues.any { it.actionId == "bad_default" && it.fieldId == "enabled" })
        assertTrue(result.issues.any { it.actionId == "BadId" })
        assertTrue(result.issues.any { it.actionId == "missing_label" })
    }

    @Test
    fun isolatesAllActionsWithDuplicateId() {
        val result = ActionCatalogParser.parse(
            catalog(
                """
                <action id="dup" label="@string/a" kind="setting" contractVersion="1" />
                <action id="dup" label="@string/b" kind="command" contractVersion="1" />
                <action id="other" label="@string/c" kind="command" contractVersion="1" />
                """
            ),
            resolver
        )

        assertTrue(result.usable)
        assertEquals(listOf("other"), result.catalog!!.actions.map { it.id })
        assertTrue(result.issues.any { it.code == CatalogIssue.Code.DUPLICATE_ACTION_ID && it.actionId == "dup" })
    }

    @Test
    fun rejectsUnknownVersionsAndMalformedXml() {
        val old = ActionCatalogParser.parse(
            """<catalog schemaVersion="1" protocolVersion="2" />""",
            resolver
        )
        assertEquals(CatalogLoadStatus.INCOMPATIBLE_VERSION, old.status)
        assertTrue(!old.usable)

        val schema = ActionCatalogParser.parse(
            """<catalog schemaVersion="2" protocolVersion="1" />""",
            resolver
        )
        assertEquals(CatalogLoadStatus.INCOMPATIBLE_VERSION, schema.status)

        val broken = ActionCatalogParser.parse("<catalog schemaVersion=\"1\"", resolver)
        assertEquals(CatalogLoadStatus.CORRUPT, broken.status)
        assertNull(broken.catalog)

        val wrongRoot = ActionCatalogParser.parse("<actions />", resolver)
        assertEquals(CatalogLoadStatus.CORRUPT, wrongRoot.status)
    }

    @Test
    fun validatesIntegerRangeAndStepAndOmittedOptional() {
        val catalog = ActionCatalogParser.parse(
            catalog(
                """
                <action id="play" label="@string/play" kind="command" contractVersion="1">
                    <param id="scene" type="enum" label="@string/scene" default="rain">
                        <option id="rain" label="@string/rain" />
                        <option id="ocean" label="@string/ocean" />
                    </param>
                    <param id="minutes" type="integer" label="@string/min" required="false"
                        min="5" max="120" step="5" />
                    <param id="loop" type="boolean" label="@string/loop" required="false" />
                </action>
                """
            ),
            resolver
        ).catalog!!.action("play")!!

        assertNotNull(ActionParamValidator.validate(catalog, mapOf("scene" to "rain")).normalized["scene"])
        assertTrue(ActionParamValidator.validate(catalog, mapOf("scene" to "rain", "minutes" to 30)).valid)
        assertTrue(ActionParamValidator.validate(catalog, mapOf("scene" to "rain", "minutes" to 5)).valid)
        assertTrue(ActionParamValidator.validate(catalog, mapOf("scene" to "rain", "minutes" to 120)).valid)

        val badStep = ActionParamValidator.validate(catalog, mapOf("scene" to "rain", "minutes" to 32))
        assertEquals(ParamValidationError.Code.STEP_MISMATCH, badStep.errors.single().code)
        val outOfRange = ActionParamValidator.validate(catalog, mapOf("scene" to "rain", "minutes" to 3))
        assertEquals(ParamValidationError.Code.OUT_OF_RANGE, outOfRange.errors.single().code)

        // false is a real value and must survive normalization.
        val loopFalse = ActionParamValidator.validate(catalog, mapOf("scene" to "rain", "loop" to false))
        assertTrue(loopFalse.valid)
        assertEquals(ParamValue.BooleanValue(false), loopFalse.normalized["loop"])

        val missing = ActionParamValidator.validate(catalog, mapOf("minutes" to 30))
        assertEquals("scene", missing.errors.single().fieldId)
        assertEquals(ParamValidationError.Code.MISSING_REQUIRED, missing.errors.single().code)

        val unknown = ActionParamValidator.validate(catalog, mapOf("scene" to "rain", "extra" to "x"))
        assertEquals("extra", unknown.errors.single().fieldId)
        assertEquals(ParamValidationError.Code.UNKNOWN_FIELD, unknown.errors.single().code)

        val nullValue = ActionParamValidator.validate(catalog, mapOf("scene" to null))
        assertEquals(ParamValidationError.Code.NULL_VALUE, nullValue.errors.single().code)

        val badOption = ActionParamValidator.validate(catalog, mapOf("scene" to "snow"))
        assertEquals(ParamValidationError.Code.INVALID_OPTION, badOption.errors.single().code)

        val wrongType = ActionParamValidator.validate(catalog, mapOf("scene" to "rain", "minutes" to "30"))
        assertEquals(ParamValidationError.Code.TYPE_MISMATCH, wrongType.errors.single().code)
    }

    @Test
    fun receiptRoundTripsThroughParcel() {
        val original = ActionReceipt("req-1", ReceiptStatus.USER_ACTION_REQUIRED, "scene", "请先登录")
        val parcel = android.os.Parcel.obtain()
        original.writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        val restored = ActionReceipt.CREATOR.createFromParcel(parcel)
        parcel.recycle()
        assertEquals(original.requestId, restored.requestId)
        assertEquals(original.status, restored.status)
        assertEquals(original.fieldId, restored.fieldId)
        assertEquals(original.message, restored.message)
    }
}
