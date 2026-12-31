package ru.pult.pc.combos;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Комбинация действий (версия 1.17): последовательность шагов, которые ПК выполняет по очереди.
 * Типы шагов: launch — запуск программы, tray — восстановление программы из трея,
 * script — запуск сценария в окне программы, delay — пауза (мс).
 * Окно программы заранее не известно (не запущена, в трее или открыта), поэтому шаг script
 * находит окно уже на момент выполнения.
 */
public final class Combo {

    public static final Set<String> STEP_TYPES = Set.of("launch", "delay", "script", "tray");
    /** Пауза шага, мс: от 0 до 60 секунд. */
    public static final int MAX_DELAY_MS = 60_000;
    static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9-]{0,63}");

    /** Шаг комбинации. Неиспользуемые поля — null. */
    public record Step(String type, String appId, String scriptId, Integer ms) {
    }

    private final String comboId;
    private final String name;
    private final List<Step> steps;

    public Combo(String comboId, String name, List<Step> steps) {
        this.comboId = comboId;
        this.name = name;
        this.steps = List.copyOf(steps);
    }

    public String comboId() { return comboId; }
    public String name() { return name; }
    public List<Step> steps() { return steps; }

    /** Ошибки проверки: пустой список — комбинация корректна. */
    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        if (comboId == null || !ID.matcher(comboId).matches()) {
            errors.add("Идентификатор: строчные латинские буквы, цифры и дефис");
        }
        if (name == null || name.isBlank()) {
            errors.add("Не задано название комбинации");
        }
        if (steps.isEmpty()) {
            errors.add("В комбинации нет шагов");
        }
        for (int i = 0; i < steps.size(); i++) {
            Step s = steps.get(i);
            String where = "шаг " + (i + 1);
            if (s.type() == null || !STEP_TYPES.contains(s.type())) {
                errors.add(where + ": неизвестный тип шага");
                continue;
            }
            switch (s.type()) {
                case "launch", "tray" -> {
                    if (s.appId() == null || s.appId().isBlank()) {
                        errors.add(where + ": не выбрана программа");
                    }
                }
                case "script" -> {
                    if (s.appId() == null || s.appId().isBlank()) {
                        errors.add(where + ": не выбрана программа для окна");
                    }
                    if (s.scriptId() == null || s.scriptId().isBlank()) {
                        errors.add(where + ": не выбран сценарий");
                    }
                }
                case "delay" -> {
                    if (s.ms() == null || s.ms() < 0 || s.ms() > MAX_DELAY_MS) {
                        errors.add(where + ": пауза от 0 до " + MAX_DELAY_MS + " мс");
                    }
                }
                default -> { }
            }
        }
        return errors;
    }

    /** Имя комбинации по времени создания (латиница для идентификатора, русский текст для названия). */
    public static String idFor(long epochMillis) {
        return "combo-" + java.time.Instant.ofEpochMilli(epochMillis).atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT));
    }
}
