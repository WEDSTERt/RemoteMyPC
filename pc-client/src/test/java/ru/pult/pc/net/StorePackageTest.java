package ru.pult.pc.net;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Сопоставление Store-приложений по имени пакета (версия 1.13). */
class StorePackageTest {

    @Test
    void packageNameFromWindowsAppsPath() {
        String exe = "C:\\Program Files\\WindowsApps\\Microsoft.WindowsNotepad_11.2609.11.0_x64__8wekyb3d8bbwe\\Notepad\\Notepad.exe";
        assertEquals(Optional.of("Microsoft.WindowsNotepad"), PultRouter.storePackageName(exe));
    }

    @Test
    void noPackageOutsideWindowsApps() {
        assertEquals(Optional.empty(), PultRouter.storePackageName("C:\\Program Files\\Docker\\Docker Desktop.exe"));
    }

    @Test
    void packageOfStoreKey() {
        assertEquals("Microsoft.WindowsNotepad", PultRouter.packageOfKey("Microsoft.WindowsNotepad_8wekyb3d8bbwe!App"));
    }

    @Test
    void packageMatchesStoreKeyCaseInsensitive() {
        String exe = "C:\\Program Files\\WindowsApps\\Microsoft.WindowsNotepad_11.2609.11.0_x64__8wekyb3d8bbwe\\Notepad\\Notepad.exe";
        String key = "Microsoft.WindowsNotepad_8wekyb3d8bbwe!App";
        assertTrue(PultRouter.storePackageName(exe).isPresent());
        assertTrue(PultRouter.packageOfKey(key).equalsIgnoreCase(PultRouter.storePackageName(exe).get()));
    }
}