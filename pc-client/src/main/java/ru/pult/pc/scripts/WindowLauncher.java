package ru.pult.pc.scripts;

/**
 * Связь движка сценариев с управлением программами (этап 3).
 * launch — запуск программы по appId; focus — вывод её окна вперёд.
 */
public interface WindowLauncher {

    /** Запуск программы по appId (раздел 4.5). */
    void launch(String appId) throws InterruptedException;

    /** Вывод окна программы на передний план (раздел 8.1, focus). */
    void focus(String appId) throws InterruptedException;

    /**
     * Актуальный дескриптор главного окна программы или null, если окна нет.
     * Нужен, потому что программа может пересоздать окно (вкладки Windows 11).
     */
    com.sun.jna.platform.win32.WinDef.HWND currentWindow(String appId);
}