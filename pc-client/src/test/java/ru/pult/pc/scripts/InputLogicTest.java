package ru.pult.pc.scripts;

import org.junit.jupiter.api.Test;
import ru.pult.pc.input.Win32Input;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Чистая логика ввода: клавиши, пересчёт координат, сравнение цвета. Реальный ввод не выполняется. */
class InputLogicTest {

    @Test
    void namedKeysMapToVirtualCodes() {
        assertEquals(0x0D, Win32Input.vkOf("Enter"));
        assertEquals(0x1B, Win32Input.vkOf("Esc"));
        assertEquals(0x11, Win32Input.VK.get("CTRL"));
    }

    @Test
    void letterAndDigitMapToAsciiVirtualCode() {
        assertEquals('S', Win32Input.vkOf("S"));
        assertEquals('S', Win32Input.vkOf("s"));
        assertEquals('5', Win32Input.vkOf("5"));
    }

    @Test
    void functionKeysMapCorrectly() {
        assertEquals(0x70, Win32Input.vkOf("F1"));
        assertEquals(0x7B, Win32Input.vkOf("F12"));
    }

    @Test
    void unknownKeyThrows() {
        assertThrows(IllegalArgumentException.class, () -> Win32Input.vkOf("Foo"));
    }

    @Test
    void absoluteCoordinatesOfVirtualScreenCornersAreInRange() {
        // Углы виртуального экрана (все мониторы) переводятся в диапазон 0..65535 (раздел 8).
        int vx = Win32Input.Native32.INSTANCE.GetSystemMetrics(Win32Input.SM_XVIRTUALSCREEN);
        int vy = Win32Input.Native32.INSTANCE.GetSystemMetrics(Win32Input.SM_YVIRTUALSCREEN);
        int vw = Win32Input.Native32.INSTANCE.GetSystemMetrics(Win32Input.SM_CXVIRTUALSCREEN);
        int vh = Win32Input.Native32.INSTANCE.GetSystemMetrics(Win32Input.SM_CYVIRTUALSCREEN);
        int[] topLeft = Win32Input.toAbsolute(vx, vy);
        int[] bottomRight = Win32Input.toAbsolute(vx + vw - 1, vy + vh - 1);
        assertEquals(0, topLeft[0]);
        assertEquals(0, topLeft[1]);
        assertEquals(65535, bottomRight[0]);
        assertEquals(65535, bottomRight[1]);
    }

    @Test
    void colorComparisonUsesBgrOrderOfGdi() {
        // COLORREF хранит 0x00BBGGRR: красный (R=255) записан как 0x0000FF.
        // Красный COLORREF должен совпасть с красным RGB 0xFF0000 и НЕ с синим 0x0000FF.
        int colorRefRed = 0x0000FF;
        assertTrue(PixelProbe.withinTolerance(colorRefRed, 0xFF0000, 0), "красный совпадает с красным");
        assertFalse(PixelProbe.withinTolerance(colorRefRed, 0x0000FF, 0), "красный не совпадает с синим");
    }

    @Test
    void colorToleranceAppliedPerChannel() {
        // Отличие по каналу R на 5 при допуске 10 — совпадение; на 11 — нет.
        assertTrue(PixelProbe.withinTolerance(0x000000, 0x050000, 10));
        assertFalse(PixelProbe.withinTolerance(0x000000, 0x0B0000, 10));
    }

    @Test
    void parseColorReadsHexRgb() {
        assertEquals(0xFF8800, PixelProbe.parseColor("#FF8800"));
    }

    @Test
    void sendCopiesAndDoesNothingForEmptyList() {
        assertDoesNotThrow(() -> Win32Input.send());
    }
}
