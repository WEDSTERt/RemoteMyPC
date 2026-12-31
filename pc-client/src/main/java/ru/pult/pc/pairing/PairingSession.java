package ru.pult.pc.pairing;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Режим сопряжения (docs/protocol.md, раздел 4.1).
 * Включается вручную на ПК. Выключается: после успешного pair, по истечении 2 минут,
 * после 5 неверных кодов подряд. Автоматической смены кода нет.
 */
public final class PairingSession {

    public static final Duration LIFETIME = Duration.ofMinutes(2);
    public static final int MAX_FAILED_ATTEMPTS = 5;

    /** Результат попытки сопряжения. */
    public enum Outcome { OK, DISABLED, INVALID_CODE, EXPIRED }

    private final Clock clock;
    private String code;
    private Instant expiresAt;
    private int failedAttempts;

    public PairingSession(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Включить режим сопряжения с новым кодом. Возвращает код. */
    public synchronized String enable(String newCode) {
        this.code = Objects.requireNonNull(newCode, "newCode");
        this.expiresAt = clock.instant().plus(LIFETIME);
        this.failedAttempts = 0;
        return code;
    }

    /** Выключить режим сопряжения и сбросить код. */
    public synchronized void disable() {
        this.code = null;
        this.expiresAt = null;
        this.failedAttempts = 0;
    }

    /** Активен ли режим сейчас (с учётом срока). */
    public synchronized boolean isActive() {
        if (code == null) {
            return false;
        }
        if (!clock.instant().isBefore(expiresAt)) {
            disable();
            return false;
        }
        return true;
    }

    /** Код, если режим активен, иначе пусто. Нужен для QR. */
    public synchronized Optional<String> currentCode() {
        return isActive() ? Optional.of(code) : Optional.empty();
    }

    /**
     * Проверка кода из pair. Нормализует пробелы и дефисы.
     * После успешной проверки режим выключается. После пятой ошибки подряд — тоже.
     */
    public synchronized Outcome attempt(String submitted) {
        if (!isActive()) {
            return Outcome.DISABLED;
        }
        String normalized = submitted == null ? "" : submitted.replace(" ", "").replace("-", "");
        if (MessageDigest.isEqual(normalized.getBytes(StandardCharsets.UTF_8),
                code.getBytes(StandardCharsets.UTF_8))) {
            disable();
            return Outcome.OK;
        }
        failedAttempts++;
        if (failedAttempts >= MAX_FAILED_ATTEMPTS) {
            disable();
        }
        return Outcome.INVALID_CODE;
    }

    /** Текущее число неверных попыток подряд (для тестов и журнала). */
    public synchronized int failedAttempts() {
        return failedAttempts;
    }
}
