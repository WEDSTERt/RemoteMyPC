package ru.pult.pc.net;

/**
 * Состояние одного соединения (docs/protocol.md, раздел 4.2).
 * Сессия становится авторизованной только после успешного auth.
 * Без неё любая команда, кроме pair, получает UNAUTHORIZED.
 */
public final class Session {

    private volatile String deviceId;

    /** Помечает сессию авторизованной для устройства. */
    public void authorize(String deviceId) {
        this.deviceId = deviceId;
    }

    /** true, если auth прошёл на этом соединении. */
    public boolean isAuthorized() {
        return deviceId != null;
    }

    /** Идентификатор устройства после auth (пусто до auth). */
    public String deviceId() {
        return deviceId;
    }
}
