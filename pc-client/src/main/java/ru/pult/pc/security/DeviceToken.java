package ru.pult.pc.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Токены устройств (docs/protocol.md, раздел 4.1 и 4.2).
 * Токен — 32 случайных байта в base64url. На ПК хранится только sha256(token) в hex.
 */
public final class DeviceToken {

    private static final SecureRandom RANDOM = new SecureRandom();

    private DeviceToken() {
    }

    /** Новый токен: 32 случайных байта в base64url без паддинга. */
    public static String generate() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** sha256(token) в hex нижнего регистра. */
    public static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 недоступен", e);
        }
    }

    /** Сравнение хэша токена в константное время. */
    public static boolean matches(String token, String expectedHash) {
        byte[] actual = hash(token).getBytes(StandardCharsets.UTF_8);
        byte[] expected = expectedHash.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(actual, expected);
    }
}
