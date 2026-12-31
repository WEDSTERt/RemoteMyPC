package ru.pult.pc.net;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Objects;
import java.util.UUID;

/**
 * Конверт сообщения протокола: {type, requestId, payload}.
 * Структура описана в docs/protocol.md, раздел 2.
 */
public record Envelope(String type, String requestId, JsonNode payload) {

    public Envelope {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(payload, "payload");
    }

    /** Разбирает JSON-строку. Бросает BadRequestException при нарушении конверта. */
    public static Envelope parse(ObjectMapper mapper, String json) throws BadRequestException {
        JsonNode root;
        try {
            root = mapper.readTree(json);
        } catch (Exception e) {
            throw new BadRequestException("Сообщение не является корректным JSON");
        }
        if (root == null || !root.isObject()) {
            throw new BadRequestException("Сообщение должно быть JSON-объектом");
        }
        String type = textField(root, "type");
        String requestId = textField(root, "requestId");
        JsonNode payload = root.get("payload");
        if (payload == null) {
            payload = mapper.createObjectNode();
        } else if (!payload.isObject()) {
            throw new BadRequestException("Поле payload должно быть объектом");
        }
        return new Envelope(type, requestId, payload);
    }

    /** Создаёт ответ с тем же requestId. */
    public static Envelope result(String requestId, ObjectNode payload) {
        return new Envelope("result", requestId, payload);
    }

    /** Создаёт ответ ошибки с тем же requestId. */
    public static Envelope error(String requestId, ErrorCode code, String message, ObjectMapper mapper) {
        ObjectNode p = mapper.createObjectNode();
        p.put("code", code.name());
        p.put("message", message);
        p.set("details", mapper.createObjectNode());
        return new Envelope("error", requestId, p);
    }

    /** Новый идентификатор для событий, которые инициирует ПК. */
    public static String newRequestId() {
        return UUID.randomUUID().toString();
    }

    /** Сериализация в JSON-строку. */
    public String toJson(ObjectMapper mapper) {
        ObjectNode root = mapper.createObjectNode();
        root.put("type", type);
        root.put("requestId", requestId);
        root.set("payload", payload);
        try {
            return mapper.writeValueAsString(root);
        } catch (Exception e) {
            throw new IllegalStateException("Не удалось сериализовать конверт", e);
        }
    }

    private static String textField(JsonNode root, String name) throws BadRequestException {
        JsonNode node = root.get(name);
        if (node == null || !node.isTextual() || node.asText().isBlank()) {
            throw new BadRequestException("Отсутствует обязательное поле " + name);
        }
        return node.asText();
    }

    /** Ошибка разбора входящего сообщения. Переводится в код BAD_REQUEST. */
    public static final class BadRequestException extends Exception {
        public BadRequestException(String message) {
            super(message);
        }
    }
}
