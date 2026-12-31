package ru.pult.pc.net;

import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import ru.pult.pc.input.Win32Input;
import ru.pult.pc.scripts.ScriptDraft;
import ru.pult.pc.scripts.ScriptStore;
import ru.pult.pc.scripts.WindowTarget;

import java.time.LocalDateTime;
import java.util.function.Consumer;

/**
 * Управление записью сценария (версия 1.16). Горячая клавиша Ctrl+F7 начинает и заканчивает запись.
 * Сценарий сохраняется в каталог сценариев с appId программы окна, в котором запись была начата.
 */
public final class RecordingController implements RecordingHook.Listener {

    private final ScriptStore scripts;
    private final java.util.function.Function<HWND, String> appIdOf;
    private final Consumer<String> notify;
    private final Consumer<String> onSaved;
    private final RecordingOverlay overlay;
    /** Последнее переднее окно программы пользователя (не системное): запись стартует в него (версия 1.16). */
    private volatile HWND lastUserWindow;
    private Recorder recorder;
    private HWND target;
    /** Программа окна записи при старте: дескриптор может быть переиспользован другим окном (версия 1.16). */
    private String targetProcess;
    /** Счётчики событий за время записи (диагностика: что пришло из Raw Input). */
    private int keysIn, buttonsIn, movesIn;

    /**
     * @param appIdOf    appId программы окна (тот же алгоритм, что в windows.list); null — окно без программы
     * @param notify     уведомление пользователю (трей и журнал)
     */
    public RecordingController(ScriptStore scripts, java.util.function.Function<HWND, String> appIdOf,
                               Consumer<String> notify, Consumer<String> onSaved, RecordingOverlay overlay) {
        this.scripts = scripts;
        this.appIdOf = appIdOf;
        this.notify = notify;
        this.onSaved = onSaved;
        this.overlay = overlay;
    }

    /** Горячая клавиша: начать или закончить запись. */
    @Override
    public synchronized void onToggle() {
        if (recorder == null) {
            start();
        } else {
            finish();
        }
    }

    /** Запоминает переднее окно программы пользователя, чтобы системные окна (Live Captions и т. п.) не становились целью. */
    public void startTracking() {
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    HWND fg = User32.INSTANCE.GetForegroundWindow();
                    if (fg != null && appIdOf.apply(fg) != null) {
                        lastUserWindow = fg;
                    }
                    Thread.sleep(250);
                } catch (InterruptedException e) {
                    return;
                } catch (RuntimeException e) {
                    // окно могло закрыться между вызовами: продолжаем
                }
            }
        }, "pult-recording-focus");
        t.setDaemon(true);
        t.start();
    }

    private void start() {
        HWND window = User32.INSTANCE.GetForegroundWindow();
        if ((window == null || appIdOf.apply(window) == null) && lastUserWindow != null) {
            window = lastUserWindow;
        }
        String process = WindowTarget.processName(window);
        String appId = appIdOf.apply(window);
        if (appId == null || process.isBlank()) {
            notify.accept("Запись не начата: активное окно не принадлежит программе");
            return;
        }
        target = window;
        targetProcess = process;
        keysIn = 0;
        buttonsIn = 0;
        movesIn = 0;
        recorder = new Recorder(appId, process, System.currentTimeMillis());
        notify.accept("Запись начата: " + process + ". Ctrl+F7 — закончить");
        overlay.started(process, System.currentTimeMillis());
    }

    private void finish() {
        recorder.dropTrailingKey("Ctrl");
        notify.accept("Получено за запись: клавиш " + keysIn + ", кнопок " + buttonsIn + ", движений " + movesIn);
        ScriptDraft draft = recorder.stop(System.currentTimeMillis());
        // appId сценария — тот же, что видит телефон у окна (windows.list), иначе сценарий не найдётся.
        // Дескриптор мог перейти к другому окну (например, LiveCaptions): переопределяем appId только если процесс тот же.
        String nowProcess = target == null ? null : WindowTarget.processName(target);
        if (target != null && targetProcess != null && targetProcess.equals(nowProcess)) {
            String current = appIdOf.apply(target);
            if (current != null) {
                draft.setAppId(current);
            }
        }
        LocalDateTime now = LocalDateTime.now();
        draft.setScriptId(Recorder.defaultId(now));
        draft.setName(Recorder.defaultName(now));
        recorder = null;
        target = null;
        java.util.List<String> errors = draft.validate(new com.fasterxml.jackson.databind.ObjectMapper());
        if (!errors.isEmpty()) {
            notify.accept("Запись не сохранена: " + errors.get(0));
            overlay.stopped("Не сохранено: " + errors.get(0));
            return;
        }
        try {
            scripts.save(draft.fileName(), draft.toJson(new com.fasterxml.jackson.databind.ObjectMapper()));
            notify.accept("Сценарий сохранён: " + draft.name() + " (" + draft.size() + " шагов)");
            overlay.stopped("Сохранено: " + draft.size() + " шагов");
            onSaved.accept(draft.scriptId());
        } catch (java.io.IOException e) {
            notify.accept("Не удалось сохранить сценарий: " + e.getMessage());
            overlay.stopped("Ошибка сохранения");
        }
    }

    /** Мышь: координаты переводятся в клиентские окна записи. */
    @Override
    public synchronized void onMouseDown(String button, int screenX, int screenY, long at) {
        if (recorder == null || target == null) return;
        buttonsIn++;
        int[] r = Win32Input.clientRectOf(target);
        recorder.mouseDown(button, screenX, screenY, r[0], r[1], r[2], r[3], at);
    }

    @Override
    public synchronized void onKeyDown(int vk, int unicode, boolean shift, boolean ctrl, boolean alt, long at) {
        if (recorder == null) return;
        keysIn++;
        recorder.keyDown(vk, unicode, shift, ctrl, alt, at);
    }

    /** Отпускание клавиши (версия 1.16). */
    @Override
    public synchronized void onKeyUp(int vk, long at) {
        if (recorder == null) return;
        recorder.keyUp(vk, at);
    }

    /** Отпускание кнопки мыши (версия 1.16): координаты переводятся в клиентские окна записи. */
    @Override
    public synchronized void onMouseUp(String button, int screenX, int screenY, long at) {
        if (recorder == null || target == null) return;
        int[] r = Win32Input.clientRectOf(target);
        recorder.mouseUp(button, screenX, screenY, r[0], r[1], r[2], r[3], at);
    }
    /** Движение мыши: путь курсора внутри окна записи (версия 1.16). */
    @Override
    public synchronized void onMouseMove(int screenX, int screenY, long at) {
        if (recorder == null || target == null) return;
        movesIn++;
        int[] r = Win32Input.clientRectOf(target);
        recorder.mouseMove(screenX, screenY, r[0], r[1], r[2], r[3], at);
    }

    /** Опрос ввода включён только во время записи (версия 1.16). */
    @Override
    public synchronized boolean isRecording() {
        return recorder != null;
    }

    public synchronized boolean recording() {
        return recorder != null;
    }
}