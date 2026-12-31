package ru.pult.pc.launchers;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import ru.pult.pc.storage.AppRegistry;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Построение команд запуска по источнику (docs/protocol.md, раздел 4.5 и 9.2). */
class AppLauncherTest {

    private final AppLauncher launcher = new AppLauncher();

    private static AppRegistry.App app(String source, String key, String exe, boolean admin) {
        return new AppRegistry.App("id-1", "Имя", source, key, exe, null,
                false, admin, false, null, 0L);
    }

    @Test
    void regularProgramGoesThroughExplorer() {
        var cmd = launcher.commandFor(app("startmenu", "C:\\Tools\\tool.exe", "C:\\Tools\\tool.exe", false));
        assertEquals(java.util.List.of("explorer.exe", "C:\\Tools\\tool.exe"), cmd.argv());
    }

    @Test
    void adminProgramRunsDirectly() {
        var cmd = launcher.commandFor(app("startmenu", "C:\\Tools\\admin.exe", "C:\\Tools\\admin.exe", true));
        assertEquals(java.util.List.of("C:\\Tools\\admin.exe"), cmd.argv());
    }

    @Test
    void storeAppLaunchedByAumidThroughExplorer() {
        var cmd = launcher.commandFor(app("store", "Microsoft.WindowsCalculator_8wekyb3d8bbwe!App", null, false));
        assertEquals("explorer.exe", cmd.argv().get(0));
        assertTrue(cmd.argv().get(1).startsWith("shell:AppsFolder\\"));
        assertTrue(cmd.argv().get(1).endsWith("Microsoft.WindowsCalculator_8wekyb3d8bbwe!App"));
    }

    @Test
    void steamLaunchedByRungameidUri() {
        var cmd = launcher.commandFor(app("steam", "292030", null, false));
        assertEquals(java.util.List.of("explorer.exe", "steam://rungameid/292030"), cmd.argv());
    }

    @Test
    void epicLaunchedByAppNameUri() {
        var cmd = launcher.commandFor(app("epic", "Sugar", null, false));
        assertEquals("com.epicgames.launcher://apps/Sugar?action=launch", cmd.argv().get(1));
    }

    @Test
    void ubisoftLaunchedByIdUri() {
        var cmd = launcher.commandFor(app("ubisoft", "12345", null, false));
        assertEquals("uplay://launch/12345/0", cmd.argv().get(1));
    }

    @Test
    void noExeAndNoUriGivesNull() {
        assertNull(launcher.commandFor(app("startmenu", "key", null, false)));
    }
}
