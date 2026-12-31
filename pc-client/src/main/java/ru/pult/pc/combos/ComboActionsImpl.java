package ru.pult.pc.combos;

import ru.pult.pc.net.PultRouter;
import ru.pult.pc.scripts.Script;
import ru.pult.pc.scripts.ScriptRunner;
import ru.pult.pc.scripts.ScriptStore;
import ru.pult.pc.scripts.WindowLauncher;
import ru.pult.pc.launchers.WindowList;
import ru.pult.pc.storage.AppRegistry;

import com.sun.jna.platform.win32.WinDef.HWND;

/**
 * Действия шагов комбинаций поверх роутера (версия 1.17): launch — открыть программу,
 * tray — восстановить из трея, script — запустить сценарий в окне программы, найденном на момент шага.
 */
public final class ComboActionsImpl implements ComboRunner.Actions {

    private static final long SCRIPT_TIMEOUT_MS = 10 * 60_000L;

    private final PultRouter router;
    private final ScriptRunner runner;
    private final WindowLauncher windowLauncher;

    public ComboActionsImpl(PultRouter router) {
        this.router = router;
        this.runner = router.scriptRunner();
        this.windowLauncher = router.windowLauncher();
    }

    @Override
    public boolean launch(String appId) {
        return router.openProgram(appId);
    }

    @Override
    public boolean restoreFromTray(String appId) {
        return router.programOf(appId)
                .map(app -> WindowList.restoreFromTray(app.exePath()))
                .orElse(false);
    }

    @Override
    public boolean runScript(String scriptId, String appId) throws InterruptedException {
        HWND window = router.windowOfApp(appId);
        if (window == null) {
            return false;
        }
        Script script = router.scriptOf(scriptId);
        if (script == null) {
            return false;
        }
        if (runner.start(script, windowLauncher, window).isEmpty()) {
            return false;
        }
        long deadline = System.currentTimeMillis() + SCRIPT_TIMEOUT_MS;
        while (runner.status() != null && System.currentTimeMillis() < deadline) {
            Thread.sleep(200);
        }
        ScriptRunner.Result last = runner.lastResult();
        return last != null && "success".equals(last.status());
    }
}
