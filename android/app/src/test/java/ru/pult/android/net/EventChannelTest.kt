package ru.pult.android.net

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import ru.pult.android.overlay.MinimizedWindow
import ru.pult.android.overlay.OverlayParser
import ru.pult.android.protocol.Envelope

/** Постоянный канал событий (версия 1.15): разбор, переподключение, сравнение списков окон. */
class EventChannelTest {

    private fun env(type: String, payload: kotlinx.serialization.json.JsonObject = buildJsonObject {}) =
        Envelope(type, "r", payload)

    @Test
    fun windowsChangedIsParsed() {
        val e = EventParser.parse(env("windows.changed", buildJsonObject { put("windows", JsonPrimitive("x")) }))
        assertTrue(e is PcEvent.WindowsChanged)
    }

    @Test
    fun appsUpdatedCarriesRevision() {
        val e = EventParser.parse(env("apps.updated", buildJsonObject { put("revision", 42L) }))
        assertEquals(PcEvent.AppsUpdated(42L), e)
    }

    @Test
    fun scriptFinishedIsParsed() {
        assertTrue(EventParser.parse(env("script.finished", buildJsonObject { put("status", "success") })) is PcEvent.ScriptFinished)
    }

    @Test
    fun unknownEventIsIgnored() {
        assertNull(EventParser.parse(env("something.else")))
    }

    @Test
    fun reconnectDelaysGrowAndCap() {
        assertEquals(1_000L, ReconnectPolicy.delayMs(0))
        assertEquals(2_000L, ReconnectPolicy.delayMs(1))
        assertEquals(4_000L, ReconnectPolicy.delayMs(2))
        assertEquals(8_000L, ReconnectPolicy.delayMs(3))
        assertEquals(15_000L, ReconnectPolicy.delayMs(4))
        assertEquals("дальше пауза не растёт", 15_000L, ReconnectPolicy.delayMs(50))
    }

    private fun w(id: Long, title: String, minimized: Boolean = false, appId: String? = "a") =
        MinimizedWindow(windowId = id, title = title, process = "P", minimized = minimized, appId = appId)

    @Test
    fun sameWindowsIgnoresOrder() {
        assertTrue(OverlayParser.sameWindows(listOf(w(1, "A"), w(2, "B")), listOf(w(2, "B"), w(1, "A"))))
    }

    @Test
    fun titleChangeIsDifferent() {
        assertFalse(OverlayParser.sameWindows(listOf(w(1, "A")), listOf(w(1, "A2"))))
    }

    @Test
    fun newWindowIsDifferent() {
        assertFalse(OverlayParser.sameWindows(listOf(w(1, "A")), listOf(w(1, "A"), w(2, "B"))))
    }

    @Test
    fun minimizeChangeIsDifferent() {
        assertFalse(OverlayParser.sameWindows(listOf(w(1, "A")), listOf(w(1, "A", minimized = true))))
    }
}