package ru.pult.pc.scripts;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Проверка сценария по разделу 8 протокола. Ошибка — SCRIPT_INVALID.
 * Правила: допустимые типы, диапазоны параметров, целевое окно до ввода,
 * допустимые клавиши, зарезервированная горячая клавиша остановки.
 */
public final class ScriptValidator {

    /** Клавиши из раздела 8.1 (буквы и цифры проверяются отдельно). */
    static final Set<String> NAMED_KEYS = Set.of(
            "Enter", "Esc", "Tab", "Space", "Backspace", "Delete", "Insert",
            "Home", "End", "PageUp", "PageDown", "Up", "Down", "Left", "Right");

    static final Set<String> MODIFIERS = Set.of("Ctrl", "Alt", "Shift", "Win");

    /** Горячая клавиша остановки сценария (раздел 8.1), в шагах key запрещена. */
    static final String RESERVED_STOP = "Ctrl+Alt+F12";

    /** Результат проверки: пустой список — сценарий корректен. */
    public static List<String> validate(Script script) {
        List<String> errors = new ArrayList<>();
        if (script.steps().isEmpty()) {
            errors.add("Сценарий без шагов");
        }
        boolean windowTargeted = false;
        for (int i = 0; i < script.steps().size(); i++) {
            Script.Step step = script.steps().get(i);
            String where = "шаг " + (i + 1) + " (" + step.type() + ")";
            if (!Script.STEP_TYPES.contains(step.type())) {
                errors.add(where + ": неизвестный тип");
                continue;
            }
            if (Script.NEEDS_WINDOW.contains(step.type()) && !windowTargeted) {
                errors.add(where + ": нет целевого окна, сначала wait_window");
            }
            switch (step.type()) {
                case "launch", "focus" -> { /* параметров нет */ }
                case "wait_window" -> {
                    windowTargeted = true;
                    if (step.process() == null && step.title() == null) {
                        errors.add(where + ": нужен process или title");
                    }
                    checkRange(errors, where, "timeoutMs", step.timeoutMs(), 1, 60000, 10000);
                }
                case "mouse_move" -> {
                    checkPercent(errors, where, "x", step.x());
                    checkPercent(errors, where, "y", step.y());
                }
                case "click" -> {
                    if (step.button() != null && !Set.of("left", "right", "middle").contains(step.button())) {
                        errors.add(where + ": button должен быть left, right или middle");
                    }
                    checkRange(errors, where, "count", step.count(), 1, 3, 1);
                }
                case "key" -> validateKeys(errors, where, step.keys());
                case "key_down", "key_up" -> validateSingleKey(errors, where, step.keys());
                case "mouse_down", "mouse_up" -> {
                    if (step.button() != null && !Set.of("left", "right", "middle").contains(step.button())) {
                        errors.add(where + ": button должен быть left, right или middle");
                    }
                    if (step.x() != null) checkPercent(errors, where, "x", step.x());
                    if (step.y() != null) checkPercent(errors, where, "y", step.y());
                }
                case "text" -> {
                    if (step.value() == null) {
                        errors.add(where + ": нет value");
                    } else if (step.value().length() > 1000) {
                        errors.add(where + ": value длиннее 1000 символов");
                    }
                }
                case "delay" -> checkRange(errors, where, "ms", step.ms(), 0, 60000, null);
                case "wait_pixel" -> {
                    checkPercent(errors, where, "x", step.x());
                    checkPercent(errors, where, "y", step.y());
                    if (step.color() == null || !step.color().matches("#[0-9A-Fa-f]{6}")) {
                        errors.add(where + ": color должен быть в формате #RRGGBB");
                    }
                    checkRange(errors, where, "tolerance", step.tolerance(), 0, 255, 10);
                    checkRange(errors, where, "timeoutMs", step.timeoutMs(), 1, 60000, 10000);
                }
                default -> errors.add(where + ": неизвестный тип");
            }
        }
        return errors;
    }

    /** Проверка сочетания клавиш: модификаторы первыми, допустимые имена, без Ctrl+Alt+F12. */
    static void validateKeys(List<String> errors, String where, String keys) {
        if (keys == null || keys.isBlank()) {
            errors.add(where + ": нет keys");
            return;
        }
        if (keys.equalsIgnoreCase(RESERVED_STOP)) {
            errors.add(where + ": " + RESERVED_STOP + " зарезервирована для остановки");
            return;
        }
        String[] parts = keys.split("\\+", -1);
        boolean seenMain = false;
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i];
            if (p.isEmpty()) {
                errors.add(where + ": пустая часть в сочетании " + keys);
                return;
            }
            boolean last = i == parts.length - 1;
            if (modifierNamed(p)) {
                if (seenMain) {
                    errors.add(where + ": модификатор " + p + " должен стоять перед клавишей");
                    return;
                }
                continue;
            }
            if (!last) {
                errors.add(where + ": " + p + " не модификатор");
                return;
            }
            seenMain = true;
            if (!isAllowedKey(p)) {
                errors.add(where + ": клавиша " + p + " не разрешена");
            }
        }
    }

    /** Модификатор по имени без учёта регистра: Ctrl, CTRL, ctrl. */
    static boolean modifierNamed(String k) {
        return MODIFIERS.stream().anyMatch(m -> m.equalsIgnoreCase(k));
    }

    /** Одиночная клавиша для key_down / key_up: модификатор или клавиша раздела 8.1. */
    static void validateSingleKey(List<String> errors, String where, String key) {
        if (key == null || key.isBlank()) {
            errors.add(where + ": нет keys");
            return;
        }
        if (key.contains("+")) {
            errors.add(where + ": key_down/key_up принимают одну клавишу, а не сочетание " + key);
            return;
        }
        if (!modifierNamed(key) && !isAllowedKey(key)) {
            errors.add(where + ": клавиша " + key + " не разрешена");
        }
    }

    static boolean isAllowedKey(String k) {
        if (k.length() == 1) {
            char c = Character.toUpperCase(k.charAt(0));
            return (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
        }
        if (k.matches("F([1-9]|1[0-2])")) {
            return true;
        }
        return NAMED_KEYS.contains(k) || NAMED_KEYS.stream()
                .anyMatch(n -> n.toLowerCase(Locale.ROOT).equals(k.toLowerCase(Locale.ROOT)));
    }

    private static void checkPercent(List<String> errors, String where, String field, Double v) {
        if (v == null) {
            errors.add(where + ": нет " + field);
        } else if (v < 0.0 || v > 100.0) {
            errors.add(where + ": " + field + " вне диапазона 0–100");
        }
    }

    private static void checkRange(List<String> errors, String where, String field,
                                   Integer v, int min, int max, Integer dflt) {
        if (v == null) {
            if (dflt == null && (field.equals("ms") || field.equals("count"))) {
                errors.add(where + ": нет " + field);
            }
            return;
        }
        if (v < min || v > max) {
            errors.add(where + ": " + field + " вне диапазона " + min + "–" + max);
        }
    }
}
