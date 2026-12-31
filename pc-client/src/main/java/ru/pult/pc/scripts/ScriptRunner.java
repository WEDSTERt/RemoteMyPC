package ru.pult.pc.scripts;

import com.sun.jna.platform.win32.WinDef.HWND;
import ru.pult.pc.input.Win32Input;

import java.util.List;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Движок сценариев (docs/protocol.md, раздел 4.8–4.10 и 8).
 * Выполняет один сценарий в фоновом потоке. Перед каждым шагом ввода проверяет,
 * что целевое окно активно; иначе останавливается с WINDOW_NOT_ACTIVE.
 * Остановка — между шагами и во время ожиданий.
 */
public final class ScriptRunner {

    /** Итог выполнения (script.finished). */
    public record Result(String runId, String scriptId, String status, long durationMs,
                         String errorCode, String errorMessage, int stepIndex) {
    }

    /** Текущее состояние (script.status). */
    public record Status(String runId, String scriptId, String state, int stepIndex, int stepsTotal, long startedAt) {
    }

    private final Consumer<String> journal;
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);
    private final List<Consumer<Result>> finishedListeners = new CopyOnWriteArrayList<>();
    /** Слушатели начала и каждого шага (версия 1.16: оверлей выполнения). */
    private final List<Consumer<Status>> stepListeners = new CopyOnWriteArrayList<>();
    private volatile Status current;
    private volatile Result lastResult;
    private volatile long lastResultAt;
    private volatile Thread worker;

    public ScriptRunner(Consumer<String> journal) {
        this.journal = Objects.requireNonNull(journal, "journal");
    }

    /** Подписка на итог сценария (для отправки script.finished клиенту). */
    /** Подписка на начало шага и на старт сценария. */
    public void onStep(Consumer<Status> listener) {
        stepListeners.add(listener);
    }

    private void notifyStep() {
        Status s = current;
        if (s == null) return;
        for (Consumer<Status> listener : stepListeners) {
            listener.accept(s);
        }
    }

    public void onFinished(Consumer<Result> listener) {
        finishedListeners.add(listener);
    }

    /** Запускает сценарий. Возвращает runId, если никакой другой сценарий не выполняется. */
    public synchronized Optional<String> start(Script script, WindowLauncher launcher) {
        return start(script, launcher, null);
    }

    /**
     * Запуск с окном, из которого запущен сценарий (версия 1.14, поле windowId в script.run).
     * При startWindow != null сценарий работает с этим окном: шаг launch пропускается, wait_window не ищет окно по процессу.
     */
    public synchronized Optional<String> start(Script script, WindowLauncher launcher, HWND startWindow) {
        if (current != null) {
            return Optional.empty();
        }
        String runId = UUID.randomUUID().toString();
        stopRequested.set(false);
        current = new Status(runId, script.scriptId(), "running", 0, script.steps().size(), System.currentTimeMillis());
        notifyStep();
        worker = new Thread(() -> execute(runId, script, launcher, startWindow), "pult-script-" + runId);
        worker.setDaemon(true);
        worker.start();
        return Optional.of(runId);
    }

    /** Запрос остановки. Возвращает true, если такой runId выполняется. */
    public synchronized boolean stop(String runId) {
        if (current == null || !current.runId().equals(runId)) {
            return false;
        }
        stopRequested.set(true);
        current = new Status(current.runId(), current.scriptId(), "stopping",
                current.stepIndex(), current.stepsTotal(), current.startedAt());
        return true;
    }

    /** Текущее состояние, или пусто, если ничего не выполняется. */
    public Status status() {
        return current;
    }

    /** Итог последнего выполнения (хранится 10 минут, раздел 4.9). */
    public Result lastResult() {
        if (lastResult == null || System.currentTimeMillis() - lastResultAt > 10 * 60_000L) {
            return null;
        }
        return lastResult;
    }

    private void execute(String runId, Script script, WindowLauncher launcher, HWND startWindow) {
        long started = System.currentTimeMillis();
        HWND target = startWindow;
        int index = 0;
        String status = "success";
        String code = null;
        String message = null;
        try {
            for (index = 0; index < script.steps().size(); index++) {
                if (stopRequested.get()) {
                    status = "stopped";
                    code = "SCRIPT_STOPPED";
                    message = "Остановлено пользователем";
                    break;
                }
                Script.Step step = script.steps().get(index);
                updateStep(runId, script, index);
                journal.accept("Сценарий " + script.scriptId() + ", шаг " + (index + 1) + ": " + step.type());

                if (Script.NEEDS_WINDOW.contains(step.type()) && target == null) {
                    throw new StepFailure("SCRIPT_INVALID", "Нет целевого окна: сначала wait_window");
                }
                // focus сам выводит окно вперёд, поэтому активность проверяется после него, а не до.
                if (!"focus".equals(step.type()) && Script.NEEDS_WINDOW.contains(step.type())
                        && !WindowTarget.isActive(target)) {
                    throw new StepFailure("WINDOW_NOT_ACTIVE", "Целевое окно не на переднем плане");
                }

                // Окно из script.run: шаг launch пропускается, окно уже открыто (версия 1.14).
                if (startWindow != null && "launch".equals(step.type())) {
                    continue;
                }
                target = runStep(step, target, launcher, script.appId(), startWindow != null);
            }
        } catch (StepFailure e) {
            status = "failed";
            code = e.code;
            message = e.getMessage();
        } catch (Exception e) {
            status = "failed";
            code = "INTERNAL";
            message = "Непредвиденная ошибка: " + e.getMessage();
            journal.accept("Сценарий " + script.scriptId() + ": " + message);
        }

        Result result = new Result(runId, script.scriptId(), status,
                System.currentTimeMillis() - started, code, message, index);
        lastResult = result;
        lastResultAt = System.currentTimeMillis();
        synchronized (this) {
            current = null;
        }
        for (Consumer<Result> listener : finishedListeners) {
            listener.accept(result);
        }
    }

    /** Выполнение одного шага. Возвращает целевое окно (может измениться после wait_window). */
    private HWND runStep(Script.Step step, HWND target, WindowLauncher launcher, String appId, boolean hasStartWindow) throws InterruptedException {
        switch (step.type()) {
            case "launch" -> launcher.launch(appId);
            case "wait_window" -> {
                // Стартовое окно из script.run уже найдено: поиск по процессу не нужен (версия 1.14).
                if (hasStartWindow && target != null) {
                    return target;
                }
                long timeout = step.timeoutMs() == null ? 10000 : step.timeoutMs();
                long deadline = System.currentTimeMillis() + timeout;
                while (true) {
                    if (stopRequested.get()) {
                        throw new StepFailure("SCRIPT_STOPPED", "Остановлено во время ожидания окна");
                    }
                    var found = WindowTarget.find(step.process(), step.title());
                    if (found.isPresent()) {
                        return found.get().handle();
                    }
                    if (System.currentTimeMillis() >= deadline) {
                        throw new StepFailure("WINDOW_NOT_FOUND", "Окно не появилось за " + timeout + " мс");
                    }
                    Thread.sleep(200);
                }
            }
            case "focus" -> {
                // Вывод вперёд через AttachThreadInput (см. PowerShellWindowController).
                // Окно пересчитывается по процессу: программа может пересоздать главное окно
                // (например, вкладки Блокнота Windows 11), и дескриптор из wait_window устаревает.
                launcher.focus(appId);
                Thread.sleep(300);
                HWND fresh = launcher.currentWindow(appId);
                if (fresh == null || !WindowTarget.isActive(fresh)) {
                    throw new StepFailure("WINDOW_NOT_ACTIVE", "Окно не вышло на передний план");
                }
                return fresh;
            }
            case "mouse_move" -> Win32Input.moveTo(target, step.x(), step.y());
            case "click" -> Win32Input.click(step.button() == null ? "left" : step.button(),
                    step.count() == null ? 1 : step.count());
            case "key" -> Win32Input.key(step.keys());
            case "key_down" -> Win32Input.keyEvent(step.keys(), true);
            case "key_up" -> Win32Input.keyEvent(step.keys(), false);
            case "mouse_down" -> {
                if (step.x() != null && step.y() != null) Win32Input.moveTo(target, step.x(), step.y());
                Win32Input.mouseButton(step.button(), true);
            }
            case "mouse_up" -> {
                if (step.x() != null && step.y() != null) Win32Input.moveTo(target, step.x(), step.y());
                Win32Input.mouseButton(step.button(), false);
            }
            case "text" -> Win32Input.text(step.value());
            case "delay" -> sleepInterruptible(step.ms() == null ? 0 : step.ms());
            case "wait_pixel" -> {
                int rgb = PixelProbe.parseColor(step.color());
                int tolerance = step.tolerance() == null ? 10 : step.tolerance();
                long timeout = step.timeoutMs() == null ? 10000 : step.timeoutMs();
                long deadline = System.currentTimeMillis() + timeout;
                while (true) {
                    if (stopRequested.get()) {
                        throw new StepFailure("SCRIPT_STOPPED", "Остановлено во время ожидания цвета");
                    }
                    if (WindowTarget.isActive(target) && PixelProbe.matches(target, step.x(), step.y(), rgb, tolerance)) {
                        break;
                    }
                    if (System.currentTimeMillis() >= deadline) {
                        throw new StepFailure("PIXEL_TIMEOUT", "Цвет не появился за " + timeout + " мс");
                    }
                    Thread.sleep(150);
                }
            }
            default -> throw new StepFailure("SCRIPT_INVALID", "Неизвестный тип шага: " + step.type());
        }
        return target;
    }

    /** Пауза, которую можно прервать остановкой (проверка каждые 100 мс). */
    private void sleepInterruptible(int ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (stopRequested.get()) {
                throw new StepFailure("SCRIPT_STOPPED", "Остановлено во время паузы");
            }
            Thread.sleep(Math.min(100, Math.max(1, end - System.currentTimeMillis())));
        }
    }

    private synchronized void updateStep(String runId, Script script, int index) {
        updateStepState(runId, script, index);
        notifyStep();
    }

    private synchronized void updateStepState(String runId, Script script, int index) {
        if (current != null && current.runId().equals(runId)) {
            current = new Status(runId, script.scriptId(), current.state(), index,
                    script.steps().size(), current.startedAt());
        }
    }

    /** Ошибка шага с кодом протокола (раздел 3). */
    static final class StepFailure extends RuntimeException {
        final String code;

        StepFailure(String code, String message) {
            super(message);
            this.code = code;
        }
    }
}
