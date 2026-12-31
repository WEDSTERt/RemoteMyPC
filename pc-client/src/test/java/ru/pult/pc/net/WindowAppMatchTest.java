package ru.pult.pc.net;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Фильтр системных окон для автосопоставления с программами (версия 1.13). */
class WindowAppMatchTest {

    @Test
    void systemWindowsAreNotMatched() {
        for (String p : new String[]{"explorer", "SystemSettings", "TextInputHost", "ApplicationFrameHost", "NVIDIA Overlay", "ShellExperienceHost"}) {
            assertTrue(PultRouter.isSystemWindowProcess(p), p);
        }
    }

    @Test
    void userProgramsAreMatched() {
        for (String p : new String[]{"Notepad", "Discord", "browser", "Happ", "tailscale-ipn", "Docker Desktop"}) {
            assertFalse(PultRouter.isSystemWindowProcess(p), p);
        }
    }

    @Test
    void emptyProcessIsSystem() {
        assertTrue(PultRouter.isSystemWindowProcess(""));
        assertTrue(PultRouter.isSystemWindowProcess(null));
    }
}