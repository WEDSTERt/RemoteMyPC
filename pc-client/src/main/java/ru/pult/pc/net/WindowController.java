package ru.pult.pc.net;

import ru.pult.pc.storage.AppRegistry;

import java.util.concurrent.TimeUnit;

/**
 * Управление окнами программ (docs/protocol.md, раздел 4.5 и 4.6).
 * focusIfRunning — вывести окно вперёд, если программа уже запущена.
 * close — WM_CLOSE всем окнам процесса, при force — завершить процесс.
 */
public interface WindowController {

    /** true, если окно программы найдено и выведено на передний план. */
    boolean focusIfRunning(AppRegistry.App app);

    /**
     * После запуска ждёт появления окна программы и выводит его вперёд.
     * Нужно потому, что окно появляется не сразу, а запущенная программа без вывода вперёд
     * открывается под полноэкранной игрой или другим активным окном.
     */
    void focusAfterLaunch(AppRegistry.App app);

    /**
     * Закрытие программы. Возвращает состояние протокола:
     * closed — процесс завершился; close_requested — программа ждёт ответа (например, о сохранении);
     * not_running — окна нет.
     */
    String close(AppRegistry.App app, boolean force, long timeout, TimeUnit unit);
}
