package ru.pult.pc.launchers;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Разбор значков трея (docs/protocol.md, раздел 4.13). */
class TrayIconsTest {

    /** Существующий exe для проверок: Блокнот Windows (не входит в служебные значки). */
    static String notepadExe() {
        return "C:\\Windows\\notepad.exe";
    }

    @Test
    void processNameTakenFromPathWithoutExtension() {
        assertEquals("Docker Desktop", TrayIcons.processOf("C:\\Docker\\Docker\\frontend\\Docker Desktop.exe"));
        assertEquals("steam", TrayIcons.processOf("C:/Steam/steam.exe"));
    }

    @Test
    void runningProgramIsIncludedWithTooltipAsName() {
        var p = TrayIcons.toProgram(notepadExe(), "Discord", Set.of("notepad"));
        assertTrue(p.isPresent());
        assertEquals("notepad", p.get().process());
        assertEquals("Discord", p.get().name(), "подсказка значка важнее имени процесса");
    }

    @Test
    void notRunningProgramIsDropped() {
        assertTrue(TrayIcons.toProgram("C:\\Apps\\Old.exe", "Old", Set.of("discord")).isEmpty());
    }

    @Test
    void nameFallsBackToProcessWhenTooltipEmpty() {
        var p = TrayIcons.toProgram(notepadExe(), "", Set.of("notepad"));
        assertTrue(p.isPresent());
        assertEquals("notepad", p.get().name(), "без подсказки имя — процесс");
    }

    @Test
    void systemIconsAreFiltered() {
        assertTrue(TrayIcons.toProgram("C:\\Windows\\explorer.exe", null, Set.of("explorer")).isEmpty());
        assertTrue(TrayIcons.toProgram("C:\\x\\java.exe", null, Set.of("java")).isEmpty());
    }

    @Test
    void emptyExePathIsDropped() {
        assertTrue(TrayIcons.toProgram("", "x", Set.of("x")).isEmpty());
        assertTrue(TrayIcons.toProgram(null, "x", Set.of("x")).isEmpty());
    }
}
