package ru.pult.pc.net;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Фоновый монитор окон (версия 1.15, раздел 5.6): раз в 500 мс берёт снимок окон,
 * и только при изменении отправляет windows.changed. Изменение: появилось или исчезло окно,
 * сменился заголовок, свёрнутость или appId.
 */
public final class WindowsMonitor implements AutoCloseable {

    /** Интервал опроса, мс. */
    static final long INTERVAL_MS = 500;

    private final Supplier<ArrayNode> snapshot;
    private final Consumer<ArrayNode> onChanged;
    private volatile boolean running;
    private Thread thread;
    private ArrayNode last;

    public WindowsMonitor(Supplier<ArrayNode> snapshot, Consumer<ArrayNode> onChanged) {
        this.snapshot = snapshot;
        this.onChanged = onChanged;
    }

    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        thread = new Thread(this::loop, "pult-windows-monitor");
        thread.setDaemon(true);
        thread.start();
    }

    private void loop() {
        while (running) {
            try {
                tick();
                Thread.sleep(INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                // Ошибка снимка не должна останавливать монитор.
            }
        }
    }

    /** Один цикл: снимок и отправка при изменении. Публичен для тестов. */
    public void tick() {
        ArrayNode current = snapshot.get();
        if (!sameWindows(last, current)) {
            last = current;
            onChanged.accept(current);
        }
    }

    /** Сравнение по windowId, title, process, minimized и appId (порядок не важен). */
    static boolean sameWindows(ArrayNode a, ArrayNode b) {
        if (a == null || b == null) {
            return a == b;
        }
        if (a.size() != b.size()) {
            return false;
        }
        java.util.Map<String, String> index = new java.util.HashMap<>();
        for (JsonNode n : a) {
            index.put(key(n), signature(n));
        }
        for (JsonNode n : b) {
            String sig = index.get(key(n));
            if (sig == null || !sig.equals(signature(n))) {
                return false;
            }
        }
        return true;
    }

    private static String key(JsonNode n) {
        return n.path("windowId").asText();
    }

    private static String signature(JsonNode n) {
        return n.path("title").asText() + "\u0001" + n.path("minimized").asBoolean()
                + "\u0001" + (n.path("appId").isNull() ? "" : n.path("appId").asText())
                + "\u0001" + n.path("process").asText();
    }

    @Override
    public synchronized void close() {
        running = false;
        if (thread != null) {
            thread.interrupt();
        }
    }
}