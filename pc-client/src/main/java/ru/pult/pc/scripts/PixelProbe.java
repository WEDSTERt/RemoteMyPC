package ru.pult.pc.scripts;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.win32.W32APIOptions;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HDC;
import com.sun.jna.platform.win32.WinDef.HWND;
import ru.pult.pc.input.Win32Input;

/**
 * Чтение цвета точки в клиентской области окна (шаг wait_pixel, раздел 8.1).
 * Точка задаётся в процентах; цвет сравнивается с допуском по каждому каналу.
 */
public final class PixelProbe {

    /** GetPixel из gdi32: в JNA-platform отсутствует. */
    interface Gdi extends Library {
        Gdi INSTANCE = Native.load("gdi32", Gdi.class, W32APIOptions.DEFAULT_OPTIONS);

        int GetPixel(HDC dc, int x, int y);
    }

    private PixelProbe() {
    }

    /** true, если цвет точки совпадает с ожидаемым в пределах допуска. */
    public static boolean matches(HWND window, double xPercent, double yPercent, int rgb, int tolerance) {
        int[] screen = Win32Input.toScreenPoint(window, xPercent, yPercent);
        int color = pixelAt(screen[0], screen[1]);
        return withinTolerance(color, rgb, tolerance);
    }

    /** Цвет пикселя экрана в формате 0xRRGGBB. */
    static int pixelAt(int x, int y) {
        HDC dc = User32.INSTANCE.GetDC(null);
        try {
            return Gdi.INSTANCE.GetPixel(dc, x, y) & 0xFFFFFF;
        } finally {
            User32.INSTANCE.ReleaseDC(null, dc);
        }
    }

    /**
     * Сравнение по каналам с допуском. GDI возвращает COLORREF в порядке BGR,
     * поэтому каналы переставляются в RGB до сравнения.
     */
    static boolean withinTolerance(int colorRef, int rgb, int tolerance) {
        int r1 = colorRef & 0xFF;
        int g1 = (colorRef >> 8) & 0xFF;
        int b1 = (colorRef >> 16) & 0xFF;
        int r2 = (rgb >> 16) & 0xFF;
        int g2 = (rgb >> 8) & 0xFF;
        int b2 = rgb & 0xFF;
        return Math.abs(r1 - r2) <= tolerance && Math.abs(g1 - g2) <= tolerance && Math.abs(b1 - b2) <= tolerance;
    }

    /** Разбор #RRGGBB в число 0xRRGGBB. */
    public static int parseColor(String hex) {
        return Integer.parseInt(hex.substring(1), 16);
    }
}