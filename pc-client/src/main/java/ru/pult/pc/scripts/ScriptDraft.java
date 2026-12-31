package ru.pult.pc.scripts;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Черновик сценария для редактора (этап 6): шаги редактируются как поля, JSON собирается
 * при сохранении. Проверка — тем же {@link ScriptValidator}, что и при загрузке.
 */
public final class ScriptDraft {

    /** Типы шагов в порядке, в котором они показываются в редакторе. */
    public static final List<String> TYPES = List.of(
            "launch", "wait_window", "focus", "mouse_move", "click", "mouse_down", "mouse_up", "key", "key_down", "key_up", "text", "delay", "wait_pixel");

    static final Set<String> INT_FIELDS = Set.of("timeoutMs", "count", "ms", "tolerance");
    static final Set<String> DOUBLE_FIELDS = Set.of("x", "y");
    static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9-]{0,63}");

    private String scriptId = "";
    private String appId = "";
    private String name = "";
    private final List<Map<String, String>> steps = new ArrayList<>();

    /** Поля, которые имеет смысл редактировать для типа шага. */
    public static List<String> fieldsFor(String type) {
        return switch (type) {
            case "wait_window" -> List.of("process", "title", "timeoutMs");
            case "mouse_move" -> List.of("x", "y");
            case "click" -> List.of("button", "count");
            case "key", "key_down", "key_up" -> List.of("keys");
            case "mouse_down", "mouse_up" -> List.of("button", "x", "y");
            case "text" -> List.of("value");
            case "delay" -> List.of("ms");
            case "wait_pixel" -> List.of("x", "y", "color", "tolerance", "timeoutMs");
            default -> List.of();
        };
    }

    /** Подпись типа для списка. */
    public static String typeLabel(String type) {
        return switch (type) {
            case "launch" -> "Запуск программы";
            case "wait_window" -> "Ждать окно";
            case "focus" -> "Вывести окно вперёд";
            case "mouse_move" -> "Перевести курсор";
            case "click" -> "Щелчок мышью";
            case "mouse_down" -> "Нажать кнопку мыши";
            case "mouse_up" -> "Отпустить кнопку мыши";
            case "key_down" -> "Нажать клавишу";
            case "key_up" -> "Отпустить клавишу";
            case "key" -> "Нажать клавиши";
            case "text" -> "Ввести текст";
            case "delay" -> "Пауза";
            case "wait_pixel" -> "Ждать цвет точки";
            default -> type;
        };
    }

    public static ScriptDraft empty() {
        return new ScriptDraft();
    }

    /** Черновик из загруженного сценария (для редактирования существующего). */
    public static ScriptDraft from(Script script) {
        ScriptDraft d = new ScriptDraft();
        d.scriptId = script.scriptId();
        d.appId = script.appId();
        d.name = script.name();
        for (Script.Step s : script.steps()) {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("type", s.type());
            put(m, "process", s.process());
            put(m, "title", s.title());
            put(m, "timeoutMs", s.timeoutMs());
            put(m, "x", s.x());
            put(m, "y", s.y());
            put(m, "button", s.button());
            put(m, "count", s.count());
            put(m, "keys", s.keys());
            put(m, "value", s.value());
            put(m, "ms", s.ms());
            put(m, "color", s.color());
            put(m, "tolerance", s.tolerance());
            d.steps.add(m);
        }
        return d;
    }

    private static void put(Map<String, String> m, String key, Object value) {
        if (value != null) {
            m.put(key, String.valueOf(value));
        }
    }

    public String scriptId() { return scriptId; }
    public void setScriptId(String v) { scriptId = v == null ? "" : v.trim(); }
    public String appId() { return appId; }
    public void setAppId(String v) { appId = v == null ? "" : v.trim(); }
    public String name() { return name; }
    public void setName(String v) { name = v == null ? "" : v.trim(); }
    public int size() { return steps.size(); }

    /** Тип шага i. */
    public String typeAt(int i) {
        return steps.get(i).get("type");
    }

    /** Значение поля шага i (пусто, если не задано). */
    public String get(int i, String field) {
        return steps.get(i).getOrDefault(field, "");
    }

    /** Задать поле шага. Пустое значение удаляет поле. */
    public void set(int i, String field, String value) {
        Map<String, String> m = steps.get(i);
        if (value == null || value.isBlank()) {
            m.remove(field);
        } else {
            m.put(field, value.trim());
        }
    }

    /** Добавить шаг в конец. Возвращает индекс. */
    public int add(String type) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("type", type);
        steps.add(m);
        return steps.size() - 1;
    }

    /** Сменить тип шага, сохраняя только поля, которые есть у нового типа. */
    public void changeType(int i, String type) {
        Map<String, String> old = steps.get(i);
        Map<String, String> m = new LinkedHashMap<>();
        m.put("type", type);
        for (String f : fieldsFor(type)) {
            if (old.containsKey(f)) {
                m.put(f, old.get(f));
            }
        }
        steps.set(i, m);
    }

    public void remove(int i) {
        steps.remove(i);
    }

    /** Переместить шаг на delta (−1 вверх, +1 вниз). true, если перемещение выполнено. */
    public boolean move(int i, int delta) {
        int j = i + delta;
        if (j < 0 || j >= steps.size()) {
            return false;
        }
        Map<String, String> tmp = steps.get(i);
        steps.set(i, steps.get(j));
        steps.set(j, tmp);
        return true;
    }

    /** Подпись шага для списка: номер, тип и краткие параметры. */
    public String label(int i) {
        String type = typeAt(i);
        StringBuilder sb = new StringBuilder();
        sb.append(i + 1).append(". ").append(typeLabel(type));
        for (String f : fieldsFor(type)) {
            String v = get(i, f);
            if (!v.isEmpty()) {
                sb.append(" · ").append(f).append('=').append(v);
            }
        }
        return sb.toString();
    }

    /** JSON сценария по разделу 8 протокола. */
    public ObjectNode toJson(ObjectMapper mapper) {
        ObjectNode root = mapper.createObjectNode();
        root.put("scriptId", scriptId);
        root.put("appId", appId);
        root.put("name", name);
        ArrayNode arr = root.putArray("steps");
        for (int i = 0; i < steps.size(); i++) {
            String type = typeAt(i);
            ObjectNode s = arr.addObject();
            s.put("type", type);
            for (String f : fieldsFor(type)) {
                String v = get(i, f);
                if (v.isEmpty()) {
                    continue;
                }
                if (INT_FIELDS.contains(f) && v.matches("-?\\d+")) {
                    s.put(f, Integer.parseInt(v));
                } else if (DOUBLE_FIELDS.contains(f) && v.matches("-?\\d+([.,]\\d+)?")) {
                    s.put(f, Double.parseDouble(v.replace(',', '.')));
                } else {
                    s.put(f, v);
                }
            }
        }
        return root;
    }

    /**
     * Проверка черновика: сначала поля (идентификаторы, числа), затем правила протокола.
     * Пустой список — сценарий можно сохранить.
     */
    public List<String> validate(ObjectMapper mapper) {
        List<String> errors = new ArrayList<>();
        if (scriptId.isEmpty()) {
            errors.add("Не задан идентификатор сценария");
        } else if (!ID.matcher(scriptId).matches()) {
            errors.add("Идентификатор: только латинские строчные буквы, цифры и дефис");
        }
        if (appId.isEmpty()) {
            errors.add("Не выбрана программа");
        }
        if (name.isEmpty()) {
            errors.add("Не задано название сценария");
        }
        for (int i = 0; i < steps.size(); i++) {
            String type = typeAt(i);
            for (String f : fieldsFor(type)) {
                String v = get(i, f);
                if (v.isEmpty()) {
                    continue;
                }
                if (INT_FIELDS.contains(f) && !v.matches("-?\\d+")) {
                    errors.add("Шаг " + (i + 1) + ": поле " + f + " должно быть целым числом");
                }
                if (DOUBLE_FIELDS.contains(f) && !v.matches("-?\\d+([.,]\\d+)?")) {
                    errors.add("Шаг " + (i + 1) + ": поле " + f + " должно быть числом");
                }
            }
        }
        if (!errors.isEmpty()) {
            return errors;
        }
        ObjectNode json = toJson(mapper);
        try {
            Script script = Script.parse(mapper, mapper.writeValueAsString(json));
            errors.addAll(ScriptValidator.validate(script));
        } catch (Exception e) {
            errors.add("Сценарий не собирается: " + e.getMessage());
        }
        return errors;
    }

    /** Имя файла сценария: идентификатор в нижнем регистре. */
    public String fileName() {
        return scriptId.toLowerCase(Locale.ROOT) + ".json";
    }
}