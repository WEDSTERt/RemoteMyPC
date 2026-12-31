package ru.pult.pc.pairing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Objects;

/**
 * Данные для QR-кода сопряжения (docs/protocol.md, раздел 6).
 * URI вида pult://pair?d=<base64url(JSON)>. Одноразовый код действует 2 минуты.
 */
public final class PairingQr {

    public static final Duration LIFETIME = Duration.ofMinutes(2);
    private static final String SCHEME = "pult://pair?d=";

    private final ObjectMapper mapper;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public PairingQr(ObjectMapper mapper, Clock clock) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Одноразовый код: 6 цифр. */
    public String newPairingCode() {
        return String.format("%06d", random.nextInt(1_000_000));
    }

    /**
     * Строит URI для QR.
     *
     * @param host          адрес ПК в домашней сети, null если не определён
     * @param tailscaleHost адрес в Tailscale, null если не настроен
     * @param port          порт сервера
     * @param fingerprint   SHA-256 сертификата сервера (hex)
     * @param pairingCode   одноразовый код
     * @param serverName    имя ПК
     */
    public String buildUri(String host, String tailscaleHost, int port,
                           String fingerprint, String pairingCode, String serverName) {
        ObjectNode root = mapper.createObjectNode();
        root.put("v", 1);
        if (host != null) {
            root.put("host", host);
        } else {
            root.putNull("host");
        }
        if (tailscaleHost != null) {
            root.put("tailscaleHost", tailscaleHost);
        } else {
            root.putNull("tailscaleHost");
        }
        root.put("port", port);
        root.put("fingerprint", fingerprint);
        root.put("pairingCode", pairingCode);
        root.put("expiresAt", clock.instant().plus(LIFETIME).getEpochSecond());
        root.put("serverName", serverName);
        try {
            byte[] json = mapper.writeValueAsBytes(root);
            return SCHEME + Base64.getUrlEncoder().withoutPadding().encodeToString(json);
        } catch (Exception e) {
            throw new IllegalStateException("Не удалось сформировать QR", e);
        }
    }

    /** Декодирование для тестов и проверки: возвращает JSON-строку из URI. */
    public static String decodePayload(String uri) {
        if (!uri.startsWith(SCHEME)) {
            throw new IllegalArgumentException("Неверная схема QR");
        }
        byte[] bytes = Base64.getUrlDecoder().decode(uri.substring(SCHEME.length()));
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
