package ru.pult.pc.net;

import java.util.Objects;

/**
 * Версия протокола MAJOR.MINOR.
 * Мажорная часть должна совпадать; минорная обратно совместима.
 * См. docs/protocol.md, раздел 10.
 */
public record ProtocolVersion(int major, int minor) {

    /** Текущая версия протокола клиента ПК. */
    public static final ProtocolVersion CURRENT = new ProtocolVersion(1, 3);

    public ProtocolVersion {
        if (major < 0 || minor < 0) {
            throw new IllegalArgumentException("Версия не может быть отрицательной");
        }
    }

    /** Разбор строки вида "1.3". Бросает IllegalArgumentException при неверном формате. */
    public static ProtocolVersion parse(String text) {
        Objects.requireNonNull(text, "text");
        String[] parts = text.split("\\.", -1);
        if (parts.length != 2) {
            throw new IllegalArgumentException("Версия должна быть в формате MAJOR.MINOR: " + text);
        }
        try {
            return new ProtocolVersion(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Версия должна содержать числа: " + text, e);
        }
    }

    /** Совместимость: совпадает мажорная часть. */
    public boolean compatibleWith(ProtocolVersion other) {
        return this.major == other.major;
    }

    @Override
    public String toString() {
        return major + "." + minor;
    }
}
