package ru.pult.pc.launchers;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Чтение реестра Windows напрямую через Advapi32Util (без запуска reg.exe).
 * reg.exe на большом разделе NotifyIconSettings занимал около 12 секунд; прямое чтение — миллисекунды.
 */
public final class RegistryReader {

    private RegistryReader() {
    }

    /** Подразделы ключа (полные пути). Пусто, если ключа нет. */
    public static List<String> subkeys(String key) {
        Optional<Root> root = Root.parse(key);
        if (root.isEmpty()) {
            return List.of();
        }
        try {
            String[] names = Advapi32Util.registryGetKeys(root.get().hive, root.get().path);
            List<String> result = new ArrayList<>();
            for (String name : names) {
                result.add(key + "\\" + name);
            }
            return result;
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /** Значение REG_SZ в ключе. */
    public static Optional<String> value(String key, String name) {
        Optional<Root> root = Root.parse(key);
        if (root.isEmpty()) {
            return Optional.empty();
        }
        try {
            if (!Advapi32Util.registryValueExists(root.get().hive, root.get().path, name)) {
                return Optional.empty();
            }
            String value = Advapi32Util.registryGetStringValue(root.get().hive, root.get().path, name);
            return value == null || value.isEmpty() ? Optional.empty() : Optional.of(value);
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /**
     * Все подразделы ключа с их строковыми значениями (REG_SZ), без запуска внешних программ.
     * Возвращает по одной карте на подраздел: имя значения -> данные.
     */
    public static List<Map<String, String>> readTree(String key) {
        Optional<Root> root = Root.parse(key);
        if (root.isEmpty()) {
            return List.of();
        }
        List<Map<String, String>> result = new ArrayList<>();
        try {
            for (String sub : Advapi32Util.registryGetKeys(root.get().hive, root.get().path)) {
                String subPath = root.get().path + "\\" + sub;
                Map<String, String> values = new HashMap<>();
                if (Advapi32Util.registryKeyExists(root.get().hive, subPath)) {
                    for (Map.Entry<String, Object> e : Advapi32Util.registryGetValues(root.get().hive, subPath).entrySet()) {
                        if (e.getValue() instanceof String s) {
                            values.put(e.getKey(), s);
                        }
                    }
                }
                result.add(values);
            }
        } catch (RuntimeException e) {
            return List.of();
        }
        return result;
    }

    /** Корень ветки реестра: разбор строки вида HKCU\path или HKLM\path. */
    record Root(WinReg.HKEY hive, String path) {
        static Optional<Root> parse(String key) {
            int slash = key.indexOf('\\');
            if (slash < 0) {
                return Optional.empty();
            }
            String hiveName = key.substring(0, slash).toUpperCase(java.util.Locale.ROOT);
            String path = key.substring(slash + 1);
            WinReg.HKEY hive = switch (hiveName) {
                case "HKCU", "HKEY_CURRENT_USER" -> WinReg.HKEY_CURRENT_USER;
                case "HKLM", "HKEY_LOCAL_MACHINE" -> WinReg.HKEY_LOCAL_MACHINE;
                default -> null;
            };
            return hive == null ? Optional.empty() : Optional.of(new Root(hive, path));
        }
    }
}
