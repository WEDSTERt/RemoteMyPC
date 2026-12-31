package ru.pult.android.apps

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AppsParserTest {

    private fun payload(json: String): JsonObject = Json.parseToJsonElement(json).let { it as JsonObject }

    @Test
    fun parsesAppsListWithRevision() {
        val list = AppsParser.parseList(payload("""
            {"revision":42,"apps":[
              {"appId":"startmenu-1a2b","name":"Блокнот","source":"startmenu","hidden":false,"iconHash":"abc"},
              {"appId":"store-9f","name":"Калькулятор","source":"store","hidden":false,"iconHash":"default"}
            ]}
        """.trimIndent()))
        assertEquals(42L, list.revision)
        assertEquals(2, list.apps.size)
        assertEquals("Блокнот", list.apps[0].name)
        assertEquals("startmenu-1a2b", list.apps[0].appId)
    }

    @Test
    fun emptyAppsListIsAllowed() {
        val list = AppsParser.parseList(payload("""{"revision":1,"apps":[]}"""))
        assertTrue(list.apps.isEmpty())
    }

    @Test
    fun missingRevisionIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            AppsParser.parseList(payload("""{"apps":[]}"""))
        }
    }

    @Test
    fun missingIconHashFallsBackToDefault() {
        val list = AppsParser.parseList(payload("""
            {"revision":1,"apps":[{"appId":"x","name":"X","source":"manual"}]}
        """.trimIndent()))
        assertEquals("default", list.apps[0].iconHash)
    }

    @Test
    fun parsesIconResponse() {
        val icon = AppsParser.parseIcon(payload("""
            {"appId":"startmenu-1a2b","iconHash":"abc123","mime":"image/png","data":"iVBORw0K"}
        """.trimIndent()))
        assertEquals("startmenu-1a2b", icon.appId)
        assertEquals("abc123", icon.iconHash)
        assertEquals("iVBORw0K", icon.pngBase64)
    }

    @Test
    fun searchIsCaseInsensitiveAndTrimmed() {
        val apps = listOf(
            PcApp("1", "Блокнот", "startmenu", false, "h"),
            PcApp("2", "Калькулятор", "store", false, "h"),
        )
        assertEquals(listOf(apps[1]), AppsParser.search(apps, "  калькул  "))
        assertEquals(listOf(apps[0]), AppsParser.search(apps, "БЛОК"))
    }

    @Test
    fun emptyQueryReturnsAll() {
        val apps = listOf(PcApp("1", "A", "store", false, "h"), PcApp("2", "B", "store", false, "h"))
        assertEquals(apps, AppsParser.search(apps, ""))
        assertEquals(apps, AppsParser.search(apps, "   "))
    }

    @Test
    fun searchWithNoMatchIsEmpty() {
        val apps = listOf(PcApp("1", "Блокнот", "startmenu", false, "h"))
        assertFalse(AppsParser.search(apps, "xyz").isNotEmpty())
    }

    @Test
    fun listRequestCarriesIncludeHidden() {
        assertEquals(false, AppsParser.listRequest(false)["includeHidden"]?.toString()?.toBoolean())
        assertEquals(true, AppsParser.listRequest(true)["includeHidden"]?.toString()?.toBoolean())
    }
}
