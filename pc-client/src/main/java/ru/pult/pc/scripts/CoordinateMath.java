package ru.pult.pc.scripts;

/**
 * Перевод экранной точки в проценты клиентской области окна (протокол, раздел 8.1).
 * Чистая функция без Win32: тестируется отдельно.
 */
public final class CoordinateMath {

    private CoordinateMath() {
    }

    /**
     * @param left,top,width,height клиентская область окна в экранных координатах
     * @return {x%, y%} с одним знаком после запятой, в диапазоне 0.0–100.0
     */
    public static double[] toPercent(int screenX, int screenY, int left, int top, int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Клиентская область окна пуста");
        }
        double x = clamp((screenX - left) * 100.0 / width);
        double y = clamp((screenY - top) * 100.0 / height);
        return new double[]{round(x), round(y)};
    }

    /** true, если точка внутри клиентской области. Пограничные точки считаются внутри. */
    public static boolean inside(int screenX, int screenY, int left, int top, int width, int height) {
        return screenX >= left && screenY >= top && screenX <= left + width && screenY <= top + height;
    }

    static double clamp(double v) {
        return Math.max(0.0, Math.min(100.0, v));
    }

    static double round(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}