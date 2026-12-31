package ru.pult.pc.launchers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.junit.jupiter.api.Assertions.*;

/** Ключ иконки (протокол 4.3/4.4, версия 1.12): стабилен, меняется при изменении exe. */
class IconKeyTest {

    @TempDir
    Path dir;

    @Test
    void missingExeGivesDefaultKey() {
        assertEquals(IconExtractor.DEFAULT_HASH, IconExtractor.keyFor(dir.resolve("none.exe")));
        assertEquals(IconExtractor.DEFAULT_HASH, IconExtractor.keyFor(null));
    }

    @Test
    void keyIsStableWhileFileUnchanged() throws Exception {
        Path exe = Files.write(dir.resolve("app.exe"), new byte[]{1, 2, 3});
        assertEquals(IconExtractor.keyFor(exe), IconExtractor.keyFor(exe));
        assertEquals(16, IconExtractor.keyFor(exe).length());
    }

    @Test
    void keyChangesWhenFileChanges() throws Exception {
        Path exe = Files.write(dir.resolve("app.exe"), new byte[]{1, 2, 3});
        String before = IconExtractor.keyFor(exe);
        Files.write(exe, new byte[]{1, 2, 3, 4, 5});
        assertNotEquals(before, IconExtractor.keyFor(exe));
    }

    @Test
    void keyChangesWhenModificationTimeChanges() throws Exception {
        Path exe = Files.write(dir.resolve("app.exe"), new byte[]{1, 2, 3});
        String before = IconExtractor.keyFor(exe);
        Files.setLastModifiedTime(exe, FileTime.fromMillis(1_000_000_000L));
        assertNotEquals(before, IconExtractor.keyFor(exe));
    }
}