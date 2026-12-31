package ru.pult.android.apps

import org.junit.Assert.assertEquals
import org.junit.Test

/** Поиск программ по названию и источнику (версия 1.17). */
class SearchSourceTest {

    private val apps = listOf(
        PcApp("steam-1", "Black Desert", "steam", false, "h1"),
        PcApp("store-1", "Black Desert", "store", false, "h2"),
        PcApp("startmenu-1", "Блокнот", "startmenu", false, "h3"),
    )

    @Test
    fun searchByNameWithSourceFindsExactVersion() {
        assertEquals(listOf(apps[0]), AppsParser.search(apps, "black steam"))
    }

    @Test
    fun searchByNameFindsAllVersions() {
        assertEquals(listOf(apps[0], apps[1]), AppsParser.search(apps, "black"))
    }

    @Test
    fun displayNameShowsSource() {
        assertEquals("Black Desert · Steam", AppsParser.displayName(apps[0]))
    }
}