package ru.pult.android.combos

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Разбор комбинаций: список и ход выполнения. */
class ComboParserTest {

    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject

    @Test
    fun parsesComboList() {
        val list = ComboParser.parseList(
            obj("""{"combos":[{"comboId":"combo-1","name":"Запуск","stepsCount":4}]}"""),
        )
        assertEquals(listOf(ComboInfo("combo-1", "Запуск", 4)), list)
    }

    @Test
    fun parsesProgressAndDetectsEnd() {
        val p = ComboParser.parseProgress(
            obj("""{"comboId":"combo-1","stepIndex":2,"stepsTotal":4,"stepType":"script","status":"running"}"""),
        )
        assertEquals(ComboProgressInfo("combo-1", 2, 4, "script", "running"), p)
        assertTrue(ComboParser.isTerminal("finished"))
        assertTrue(ComboParser.isTerminal("stopped"))
        assertFalse(ComboParser.isTerminal("running"))
    }
}