package ru.pult.android.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Имена файлов дискового кэша иконок: один appId — один префикс, ключ очищается. */
class IconCacheNamingTest {

    @Test
    fun sameAppAndKeyGiveSameName() {
        assertEquals(IconCache.fileName("notepad", "ab12"), IconCache.fileName("notepad", "ab12"))
    }

    @Test
    fun sameAppDifferentKeySharesPrefixOnly() {
        val a = IconCache.fileName("notepad", "ab12")
        val b = IconCache.fileName("notepad", "cd34")
        assertEquals(a.substringBefore("__"), b.substringBefore("__"))
        assertNotEquals(a, b)
    }

    @Test
    fun differentAppsDoNotCollide() {
        assertNotEquals(
            IconCache.fileName("notepad", "ab12").substringBefore("__"),
            IconCache.fileName("mspaint", "ab12").substringBefore("__"),
        )
    }

    @Test
    fun unsafeCharactersInKeyAreReplaced() {
        val name = IconCache.fileName("app", "../x/y")
        assertFalse(name.contains("/"))
        assertTrue(name.endsWith(".png"))
    }
}