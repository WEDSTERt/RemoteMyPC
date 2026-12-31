package ru.pult.pc.input;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Расширенные клавиши для SendInput со скан-кодом (версия 1.16). */
class ExtendedKeyTest {

    @Test
    void arrowsAndEditingKeysAreExtended() {
        for (int vk : new int[]{0x25, 0x26, 0x27, 0x28, 0x2D, 0x2E, 0x21, 0x22, 0x23, 0x24}) {
            assertTrue(Win32Input.isExtendedKey(vk), "расширенная: 0x" + Integer.toHexString(vk));
        }
    }

    @Test
    void letterAndDigitKeysAreNotExtended() {
        for (int vk : new int[]{0x41, 0x57, 0x30, 0x39, 0x0D, 0x20, 0x11, 0x10, 0x12}) {
            assertFalse(Win32Input.isExtendedKey(vk), "обычная: 0x" + Integer.toHexString(vk));
        }
    }
}