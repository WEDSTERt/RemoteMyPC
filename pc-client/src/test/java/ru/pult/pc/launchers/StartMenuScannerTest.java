package ru.pult.pc.launchers;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Разбор ярлыков «Пуска» (docs/protocol.md, раздел 9.1, startmenu). */
class StartMenuScannerTest {

    @TempDir
    Path dir;

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void parsesShortcutRecordWithStringPath() throws Exception {
        // Фикстура в точности как выдаёт PowerShell (ConvertTo-Json), Path — строка.
        Path exe = Files.createFile(dir.resolve("app.exe"));
        String json = "{\"Path\":\"C:\\\\Menu\\\\App.lnk\",\"Target\":\"" + exe.toString().replace("\\", "\\\\")
                + "\",\"Args\":\"\"}";
        var scanner = new StartMenuScanner(mapper, List.of());
        var result = scanner.toShortcut(mapper.readTree(json));
        assertTrue(result.isPresent(), "запись со строковым Path должна разбираться");
        assertEquals("App", result.get().name());
        assertEquals(exe, result.get().target());
    }

    @Test
    void skipsWhenTargetMissingOnDisk() throws Exception {
        String json = "{\"Path\":\"C:\\\\Menu\\\\Gone.lnk\",\"Target\":\"C:\\\\nope\\\\gone.exe\",\"Args\":\"\"}";
        assertTrue(new StartMenuScanner(mapper, List.of()).toShortcut(mapper.readTree(json)).isEmpty());
    }

    @Test
    void skipsNonExeTargets() throws Exception {
        String json = "{\"Path\":\"C:\\\\Menu\\\\Doc.lnk\",\"Target\":\"C:\\\\Docs\\\\readme.txt\",\"Args\":\"\"}";
        assertTrue(new StartMenuScanner(mapper, List.of()).toShortcut(mapper.readTree(json)).isEmpty());
    }

    @Test
    void skipsEmptyTarget() throws Exception {
        String json = "{\"Path\":\"C:\\\\Menu\\\\Empty.lnk\",\"Target\":\"\",\"Args\":\"\"}";
        assertTrue(new StartMenuScanner(mapper, List.of()).toShortcut(mapper.readTree(json)).isEmpty());
    }

    @Test
    void emptyRootsGiveNoShortcuts() {
        assertTrue(new StartMenuScanner(mapper, List.of(dir.resolve("missing"))).scan().isEmpty());
    }
}
