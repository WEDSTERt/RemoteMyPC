package ru.pult.pc.combos;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Исполнитель комбинаций (версия 1.17): шаги выполняются по очереди. Прогресс отдаётся подписчикам
 * (телефону через событие combo.progress). Действия с программами и сценариями передаются через {@link Actions}.
 */
public final class ComboRunner {

    /** Действия над программами и сценариями. Каждое возвращает true, если шаг выполнен. */
    public interface Actions {
        /** Открыть программу: вывести вперёд, если открыта; иначе запустить. */
        boolean launch(String appId) throws InterruptedException;
        /** Восстановление программы из трея (окно скрыто или свёрнуто). */
        boolean restoreFromTray(String appId) throws InterruptedException;
        /** Запуск сценария в окне программы и ожидание его окончания. */
        boolean runScript(String scriptId, String appId) throws InterruptedException;
    }

    /** Ход выполнения: шаг N из M и статус (running, done, skipped, finished, stopped). */
    public record Progress(String comboId, int stepIndex, int stepsTotal, String stepType, String status) {
    }

    private final Actions actions;
    private final java.util.function.Consumer<String> journal;
    private final List<Consumer<Progress>> listeners = new CopyOnWriteArrayList<>();
    private volatile boolean stopRequested;
    private volatile String running;

    public ComboRunner(Actions actions, java.util.function.Consumer<String> journal) {
        this.actions = actions;
        this.journal = journal;
    }

    public void onProgress(Consumer<Progress> listener) {
        listeners.add(listener);
    }

    /** Выполняет комбинацию синхронно. Возвращает true, если все шаги выполнены. */
    public boolean run(Combo combo) throws InterruptedException {
        running = combo.comboId();
        stopRequested = false;
        int total = combo.steps().size();
        try {
            boolean ok = true;
            for (int i = 0; i < total; i++) {
                if (stopRequested) {
                    emit(combo, i, total, null, "stopped");
                    journal.accept("Комбинация «" + combo.name() + "» остановлена на шаге " + (i + 1));
                    return false;
                }
                Combo.Step s = combo.steps().get(i);
                emit(combo, i, total, s.type(), "running");
                boolean done = switch (s.type()) {
                    case "launch" -> actions.launch(s.appId());
                    case "tray" -> actions.restoreFromTray(s.appId());
                    case "script" -> actions.runScript(s.scriptId(), s.appId());
                    case "delay" -> pause(s.ms());
                    default -> false;
                };
                emit(combo, i, total, s.type(), done ? "done" : "skipped");
                journal.accept("Комбинация «" + combo.name() + "», шаг " + (i + 1) + " (" + s.type() + "): "
                        + (done ? "выполнен" : "пропущен"));
                // Пропуск шага не останавливает комбинацию: окна могут быть в любом состоянии.
                ok &= done;
            }
            emit(combo, total, total, null, "finished");
            return ok;
        } finally {
            running = null;
        }
    }

    /** Остановка: текущий шаг завершается, следующие не выполняются. */
    public void stop() {
        stopRequested = true;
    }

    /** Идентификатор выполняемой комбинации или null. */
    public String running() {
        return running;
    }

    private void emit(Combo combo, int index, int total, String type, String status) {
        Progress p = new Progress(combo.comboId(), index, total, type, status);
        for (Consumer<Progress> l : listeners) {
            l.accept(p);
        }
    }

    private boolean pause(Integer ms) throws InterruptedException {
        long left = ms == null ? 0 : ms;
        while (left > 0 && !stopRequested) {
            long step = Math.min(200, left);
            Thread.sleep(step);
            left -= step;
        }
        return true;
    }
}
