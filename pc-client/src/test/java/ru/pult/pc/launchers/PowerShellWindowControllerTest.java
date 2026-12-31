package ru.pult.pc.launchers;

import org.junit.jupiter.api.Test;
import ru.pult.pc.storage.AppRegistry;

import static org.junit.jupiter.api.Assertions.*;

/** Определение процесса программы для управления окном (этап 3). */
class PowerShellWindowControllerTest {

    private static AppRegistry.App app(String source, String key, String exe) {
        return new AppRegistry.App("id", "Имя", source, key, exe, null, false, false, false, null, 0L);
    }

    @Test
    void storeNotepadMapsToNotepadProcess() {
        assertEquals("Notepad",
                PowerShellWindowController.processNameOf(
                        app("store", "Microsoft.WindowsNotepad_8wekyb3d8bbwe!App", null)));
    }

    @Test
    void unknownStorePackageHasNoProcess() {
        assertNull(PowerShellWindowController.processNameOf(
                app("store", "Some.Unknown_8wekyb3d8bbwe!App", null)));
    }

    @Test
    void startmenuUsesExeNameWithoutExtension() {
        assertEquals("notepad++",
                PowerShellWindowController.processNameOf(
                        app("startmenu", "key", "C:\\Program Files\\Notepad++\\notepad++.exe")));
    }

    @Test
    void startmenuWithoutExePathHasNoProcess() {
        assertNull(PowerShellWindowController.processNameOf(app("startmenu", "key", null)));
    }

    @Test
    void unsafeProcessNameIsRejected() {
        // Имя с кавычкой не должно попасть в PowerShell-скрипт.
        assertNull(PowerShellWindowController.processNameOf(
                app("startmenu", "key", "C:\\x\\evil'; calc.exe")));
    }
}
