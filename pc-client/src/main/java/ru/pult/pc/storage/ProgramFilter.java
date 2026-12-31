package ru.pult.pc.storage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Фильтр и дедупликация найденных программ (docs/protocol.md, раздел 9.1a).
 * Деинсталляторы и установщики исключаются. Программа из нескольких источников
 * попадает в список один раз: предпочтение отдаётся источнику с exe.
 */
public final class ProgramFilter {

    /** Имена, которые начинаются с этих слов, относятся к удалению или установке. */
    private static final Pattern REMOVAL_NAME = Pattern.compile(
            "^(uninstall|удалить|деинсталлировать|uninstaller)\\b.*|.*\\buninst\\b.*|.*\\bunins\\d*\\b.*",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);

    /** Установочные и служебные exe, которые не являются программой. */
    private static final Set<String> SETUP_EXE = Set.of(
            "setup.exe", "installer.exe", "install.exe", "uninstall.exe", "uninst.exe");

    /** Обёртки, которые запускают программу вместо себя. */
    private static final Set<String> WRAPPER_EXE = Set.of("msiexec.exe", "rundll32.exe", "cmd.exe");

    /** Приоритет источников: меньше — важнее (раздел 9.1a). */
    private static final Map<String, Integer> PRIORITY = Map.of(
            "steam", 0, "epic", 0, "gog", 0, "ubisoft", 0, "manual", 1, "startmenu", 2, "store", 3);

    private ProgramFilter() {
    }

    /** true, если программа — деинсталлятор, установщик или служебная обёртка. */
    public static boolean isExcluded(String name, String exePath) {
        if (name != null && REMOVAL_NAME.matcher(name.trim()).matches()) {
            return true;
        }
        if (exePath == null || exePath.isBlank()) {
            return false;
        }
        String file = fileName(exePath);
        return SETUP_EXE.contains(file) || WRAPPER_EXE.contains(file)
                || file.matches("unins\\d+\\.exe") || file.contains("uninst");
    }

    /** Ключ для сравнения одной и той же программы из разных источников. */
    public static String dedupKey(String name) {
        if (name == null) {
            return "";
        }
        return name.trim().toLowerCase(Locale.ROOT)
                .replaceAll("\\(\\s*(64|32)[ -]?bit\\s*\\)", " ")
                .replaceAll("\\b(64|32)[ -]?bit\\b", " ")
                .replaceAll("\\(\\s*(x64|x86|wow|\\d+)\\s*\\)", " ")
                .replaceAll("\\b(x64|x86|wow)\\b", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    /**
     * Оставляет по одному кандидату на программу. Среди совпавших побеждает источник
     * с большим приоритетом (меньшее число); при равенстве — первый встреченный.
     */
    public static <T> List<T> dedupe(List<T> items, java.util.function.Function<T, String> nameOf,
                                     java.util.function.Function<T, String> sourceOf) {
        Map<String, T> best = new HashMap<>();
        Map<String, Integer> bestPriority = new HashMap<>();
        List<String> order = new ArrayList<>();
        for (T item : items) {
            String key = dedupKey(nameOf.apply(item));
            int p = PRIORITY.getOrDefault(sourceOf.apply(item), 9);
            if (!best.containsKey(key)) {
                order.add(key);
                best.put(key, item);
                bestPriority.put(key, p);
            } else if (p < bestPriority.get(key)) {
                best.put(key, item);
                bestPriority.put(key, p);
            }
        }
        List<T> result = new ArrayList<>();
        for (String key : order) {
            result.add(best.get(key));
        }
        return result;
    }

    private static String fileName(String path) {
        int slash = Math.max(path.lastIndexOf('\\'), path.lastIndexOf('/'));
        return (slash >= 0 ? path.substring(slash + 1) : path).toLowerCase(Locale.ROOT);
    }
}
