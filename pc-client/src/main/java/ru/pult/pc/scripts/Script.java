package ru.pult.pc.scripts;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Модель сценария (docs/protocol.md, раздел 8).
 * Сценарий хранится в JSON-файле на ПК; телефону передаются только метаданные.
 */
public final class Script {

    /** Шаг сценария. Параметры зависят от типа; неиспользуемые поля — null. */
    public record Step(String type, String process, String title, Integer timeoutMs,
                       Double x, Double y, String button, Integer count, String keys,
                       String value, Integer ms, String color, Integer tolerance) {
    }

    private final String scriptId;
    private final String appId;
    private final String name;
    private final List<Step> steps;

    public Script(String scriptId, String appId, String name, List<Step> steps) {
        this.scriptId = Objects.requireNonNull(scriptId, "scriptId");
        this.appId = Objects.requireNonNull(appId, "appId");
        this.name = Objects.requireNonNull(name, "name");
        this.steps = List.copyOf(steps);
    }

    public String scriptId() {
        return scriptId;
    }

    public String appId() {
        return appId;
    }

    public String name() {
        return name;
    }

    public List<Step> steps() {
        return steps;
    }

    /** Разбор JSON-описания из раздела 8. Ошибка формата — IllegalArgumentException. */
    public static Script parse(ObjectMapper mapper, String json) {
        JsonNode root;
        try {
            root = mapper.readTree(json);
        } catch (Exception e) {
            throw new IllegalArgumentException("Сценарий не является корректным JSON", e);
        }
        String scriptId = text(root, "scriptId");
        String appId = text(root, "appId");
        String name = text(root, "name");
        if (scriptId == null || appId == null || name == null) {
            throw new IllegalArgumentException("Не заданы scriptId, appId или name");
        }
        JsonNode stepsNode = root.get("steps");
        if (stepsNode == null || !stepsNode.isArray()) {
            throw new IllegalArgumentException("steps должен быть массивом");
        }
        List<Step> steps = new ArrayList<>();
        for (JsonNode s : stepsNode) {
            steps.add(parseStep(s));
        }
        return new Script(scriptId, appId, name, steps);
    }

    static Step parseStep(JsonNode s) {
        String type = text(s, "type");
        if (type == null) {
            throw new IllegalArgumentException("У шага нет type");
        }
        return new Step(
                type,
                text(s, "process"),
                text(s, "title"),
                integer(s, "timeoutMs"),
                decimal(s, "x"),
                decimal(s, "y"),
                text(s, "button"),
                integer(s, "count"),
                text(s, "keys"),
                text(s, "value"),
                integer(s, "ms"),
                text(s, "color"),
                integer(s, "tolerance"));
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v != null && v.isTextual() ? v.asText() : null;
    }

    private static Integer integer(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v != null && v.isNumber() ? v.asInt() : null;
    }

    private static Double decimal(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v != null && v.isNumber() ? v.asDouble() : null;
    }

    /** Типы шагов из раздела 8.1. */
    static final Set<String> STEP_TYPES = Set.of(
            "launch", "wait_window", "focus", "mouse_move", "click", "mouse_down", "mouse_up", "key", "key_down", "key_up", "text", "delay", "wait_pixel");

    /** Шаги, которым нужно целевое окно (раздел 8.1). */
    static final Set<String> NEEDS_WINDOW = Set.of(
            "focus", "mouse_move", "click", "mouse_down", "mouse_up", "key", "key_down", "key_up", "text", "wait_pixel");

    static Optional<String> typeOf(Step step) {
        return STEP_TYPES.contains(step.type()) ? Optional.of(step.type()) : Optional.empty();
    }
}
