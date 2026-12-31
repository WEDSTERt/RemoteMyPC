package ru.pult.pc.storage;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Фильтр и дедупликация на именах из реального списка (раздел 9.1a). */
class ProgramFilterTest {

    @Test
    void uninstallersByNameAreExcluded() {
        for (String name : List.of("Uninstall Cheat Engine", "Удалить HoYoPlay", "Uninstall",
                "Uninstall or Repair Total Commander", "Удалить KeyDominator3",
                "Uninstall СПО Справки БК", "Uninstall Node.js", "Uninstall - PURPLE")) {
            assertTrue(ProgramFilter.isExcluded(name, null), name);
        }
    }

    @Test
    void installersByExeAreExcluded() {
        assertTrue(ProgramFilter.isExcluded("Игра", "C:\\Games\\G\\G1Classic-SystemPack-uninst.exe"),
                "uninst в имени exe");
        assertTrue(ProgramFilter.isExcluded("X", "C:\\x\\setup.exe"), "setup.exe");
        assertTrue(ProgramFilter.isExcluded("Visual Studio Installer", "C:\\VS\\Installer\\setup.exe"));
        assertTrue(ProgramFilter.isExcluded("X", "C:\\Program Files (x86)\\AirDroid\\uninst.exe"));
        assertTrue(ProgramFilter.isExcluded("X", "C:\\Program Files\\Lian-Li\\uninstall.exe"));
        assertTrue(ProgramFilter.isExcluded("ASUS CPU-Z", "C:\\CPUID\\unins000.exe"));
    }

    @Test
    void wrapperExesAreExcluded() {
        assertTrue(ProgramFilter.isExcluded("СПО Справки БК", "C:\\WINDOWS\\system32\\msiexec.exe"));
        assertTrue(ProgramFilter.isExcluded("Install movie codec", "C:\\WINDOWS\\system32\\rundll32.exe"));
        assertTrue(ProgramFilter.isExcluded("Install Additional Tools for Node.js", "C:\\Windows\\System32\\cmd.exe"));
    }

    @Test
    void realProgramsAreNotExcluded() {
        assertFalse(ProgramFilter.isExcluded("Google Chrome", "C:\\Program Files\\Google\\Chrome\\chrome.exe"));
        assertFalse(ProgramFilter.isExcluded("Notepad++", "C:\\Program Files\\Notepad++\\notepad++.exe"));
        assertFalse(ProgramFilter.isExcluded("Блокнот", null));
        assertFalse(ProgramFilter.isExcluded("Калькулятор", null));
        // «Установка» в названии игры не должна отсекать игру
        assertFalse(ProgramFilter.isExcluded("Installation Simulator", "C:\\g\\sim.exe"));
    }

    @Test
    void dedupKeyIgnoresServiceWordsAndCase() {
        assertEquals(ProgramFilter.dedupKey("Python 3.13 (64-bit)"),
                ProgramFilter.dedupKey("python 3.13"));
        assertEquals(ProgramFilter.dedupKey("Google Chrome"), ProgramFilter.dedupKey("google  chrome"));
        assertEquals(ProgramFilter.dedupKey("Windows PowerShell ISE (x86) (1)"),
                ProgramFilter.dedupKey("windows powershell ise"));
    }

    @Test
    void sameProgramFromTwoSourcesBecomesOneEntryPreferringExe() {
        record Item(String name, String source) {}
        List<Item> items = List.of(
                new Item("Google Chrome", "store"),
                new Item("Google Chrome", "startmenu"),
                new Item("Discord", "store"));
        List<Item> result = ProgramFilter.dedupe(items, Item::name, Item::source);
        assertEquals(2, result.size());
        assertEquals("startmenu", result.stream()
                .filter(i -> i.name().equals("Google Chrome")).findFirst().orElseThrow().source());
    }

    @Test
    void steamWinsOverStoreForSameGame() {
        record Item(String name, String source) {}
        List<Item> result = ProgramFilter.dedupe(
                List.of(new Item("Dota 2", "store"), new Item("Dota 2", "steam")),
                Item::name, Item::source);
        assertEquals(1, result.size());
        assertEquals("steam", result.get(0).source());
    }
}
