package ru.pult.android.overlay

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayParserTest {

    private fun payload(json: String): JsonObject = Json.parseToJsonElement(json) as JsonObject

    @Test
    fun parsesWindowsListWithAndWithoutAppId() {
        val list = OverlayParser.parseList(payload("""
            {"windows":[
              {"windowId":263484,"title":"Discord","process":"Discord","appId":"startmenu-3f2a"},
              {"windowId":721878,"title":"GearUP","process":"gearup_booster","appId":null}
            ]}
        """.trimIndent()))
        assertEquals(2, list.size)
        assertEquals(263484L, list[0].windowId)
        assertEquals("startmenu-3f2a", list[0].appId)
        assertNull(list[1].appId)
    }

    @Test
    fun emptyListIsAllowed() {
        assertTrue(OverlayParser.parseList(payload("""{"windows":[]}""")).isEmpty())
    }

    @Test
    fun missingWindowsFieldGivesEmptyList() {
        assertTrue(OverlayParser.parseList(payload("""{}""")).isEmpty())
    }

    @Test
    fun restoreBodyCarriesProcessAndTitleForRecheck() {
        val window = MinimizedWindow(263484L, "Discord", "Discord", null)
        val body = OverlayParser.restoreRequest(window)
        assertEquals(263484L, body["windowId"].toString().toLong())
        assertEquals("Discord", body["process"].toString().trim('"'))
        assertEquals("Discord", body["title"].toString().trim('"'))
    }

    @Test
    fun labelFallsBackToProcessWhenTitleEmpty() {
        assertEquals("gearup_booster", OverlayParser.label(MinimizedWindow(1L, "", "gearup_booster", null)))
        assertEquals("Discord", OverlayParser.label(MinimizedWindow(1L, "Discord", "Discord", null)))
    }

    @Test
    fun parsesTrayProgramsWithAndWithoutWindow() {
        val programs = OverlayParser.parseTray(payload("""
            {"programs":[
              {"process":"Docker Desktop","name":"Docker Desktop","appId":"startmenu-9c1d","hasWindow":false,"windowId":null},
              {"process":"Tailscale","name":"Tailscale","appId":null,"hasWindow":true,"windowId":3021456}
            ]}
        """.trimIndent()))
        assertEquals(2, programs.size)
        assertFalse(programs[0].hasWindow)
        assertNull(programs[0].windowId)
        assertTrue(programs[1].hasWindow)
        assertEquals(3021456L, programs[1].windowId)
        assertNull(programs[1].appId)
    }

    @Test
    fun launchRequestOnlyWhenAppIdKnown() {
        val withApp = TrayProgram("Docker Desktop", "Docker Desktop", "startmenu-9c1d", false, null)
        val without = TrayProgram("Tailscale", "Tailscale", null, true, 1L)
        assertEquals("startmenu-9c1d", OverlayParser.launchRequest(withApp)!!["appId"].toString().trim('"'))
        assertNull(OverlayParser.launchRequest(without))
    }

    @Test
    fun trayProgramRestoreUsesWindowIdAndProcess() {
        val p = TrayProgram("Discord", "Discord", null, true, 263484L)
        val body = OverlayParser.restoreRequest(p)
        assertEquals(263484L, body["windowId"].toString().toLong())
        assertEquals("Discord", body["process"].toString().trim('"'))
    }}
