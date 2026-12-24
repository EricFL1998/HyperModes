package com.banana.hypermodes.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlCenterCardHookTest {
    @Test
    fun `focus spec is the OS4 native tile spec`() {
        assertEquals("hypermodes_focus", ControlCenterCardHook.FOCUS_CARD_SPEC)
    }

    @Test
    fun `OS4 factory resolver selects createTile String overload only`() {
        val method = ControlCenterCardHook.resolveCreateTileMethod(FakeFactory::class.java)
        assertEquals("createTile", method.name)
        assertSame(String::class.java, method.parameterTypes.single())
    }

    @Test
    fun `OS4 repository resolver selects TileSpec and user id overload`() {
        val spec = FakeTileSpec("hypermodes_focus")
        val method = ControlCenterCardHook.resolveAddTileMethod(FakeInteractor::class.java, spec)
        assertEquals("addTile", method.name)
        assertSame(FakeTileSpec::class.java, method.parameterTypes[0])
        assertSame(Int::class.javaPrimitiveType, method.parameterTypes[1])
    }

    private class FakeFactory {
        fun createTile(spec: String): Any = spec
        fun createTile(spec: Any): Any = spec
    }

    @Test
    fun `appendFocusSpec removes focus spec when tile is disabled`() {
        val original = listOf("qs", "wifi")
        val filtered = ControlCenterCardHook.appendFocusSpec(original, enabled = false)
        assertEquals(original, filtered)
        val withStale = ControlCenterCardHook.appendFocusSpec(listOf("qs", "hypermodes_focus"), enabled = false)
        assertEquals(listOf("qs"), withStale)
        val added = ControlCenterCardHook.appendFocusSpec(original, enabled = true)
        assertEquals(listOf("qs", "wifi", "hypermodes_focus"), added)
    }

    @Test
    fun `OS4 repository resolver selects removeTile overload`() {
        val spec = FakeTileSpec("hypermodes_focus")
        val method = ControlCenterCardHook.resolveRemoveTileMethod(FakeInteractor::class.java, spec)
        assertEquals("removeTile", method?.name)
        assertTrue(method != null)
        assertNull(ControlCenterCardHook.resolveRemoveTileMethod(FakeFactory::class.java, spec))
    }

    private data class FakeTileSpec(val value: String)
    private class FakeInteractor {
        fun addTile(spec: FakeTileSpec, userId: Int) = Unit
        fun addTile(spec: String, userId: Int) = Unit
        fun removeTile(spec: FakeTileSpec, userId: Int) = Unit
    }
}
