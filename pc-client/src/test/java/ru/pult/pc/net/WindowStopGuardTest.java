package ru.pult.pc.net;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** window.stop не останавливает системные процессы и сам клиент Пульта (протокол 4.17). */
class WindowStopGuardTest {

    @Test
    void systemProcessesAreProtected() {
        for (String name : new String[]{"explorer", "dwm", "csrss", "winlogon", "svchost", "sihost", "java", "JAVAW"}) {
            assertTrue(PultRouter.isProtectedProcess(name), name);
        }
    }

    @Test
    void userProgramsAreNotProtected() {
        for (String name : new String[]{"Discord", "Notepad", "Docker Desktop", "chrome", "browser"}) {
            assertFalse(PultRouter.isProtectedProcess(name), name);
        }
    }

    @Test
    void emptyProcessNameIsProtected() {
        assertTrue(PultRouter.isProtectedProcess(""));
        assertTrue(PultRouter.isProtectedProcess(null));
    }
}