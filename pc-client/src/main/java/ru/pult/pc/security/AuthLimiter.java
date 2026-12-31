package ru.pult.pc.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Блокировка неудачных auth по deviceId (docs/protocol.md, раздел 4.2):
 * 5 неудач подряд — блокировка на 60 секунд.
 */
public final class AuthLimiter {

    public static final int MAX_FAILURES = 5;
    public static final Duration LOCK = Duration.ofSeconds(60);

    private final Clock clock;
    private final Map<String, Integer> failures = new HashMap<>();
    private final Map<String, Instant> lockedUntil = new HashMap<>();

    public AuthLimiter(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** true, если deviceId сейчас заблокирован. */
    public synchronized boolean isLocked(String deviceId) {
        Instant until = lockedUntil.get(deviceId);
        if (until == null) {
            return false;
        }
        if (clock.instant().isBefore(until)) {
            return true;
        }
        lockedUntil.remove(deviceId);
        failures.remove(deviceId);
        return false;
    }

    /** Зафиксировать неудачу. При пятой подряд включает блокировку. */
    public synchronized void recordFailure(String deviceId) {
        int count = failures.merge(deviceId, 1, Integer::sum);
        if (count >= MAX_FAILURES) {
            lockedUntil.put(deviceId, clock.instant().plus(LOCK));
        }
    }

    /** Успешный auth сбрасывает счётчик. */
    public synchronized void recordSuccess(String deviceId) {
        failures.remove(deviceId);
        lockedUntil.remove(deviceId);
    }
}
