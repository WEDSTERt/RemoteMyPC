package ru.pult.pc.net;

import ru.pult.pc.scripts.CoordinateMath;
import ru.pult.pc.scripts.ScriptDraft;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Запись сценария (версия 1.16). Хранит состояние клавиш и кнопок мыши:
 * нажатие → key_down / mouse_down, отпускание → key_up / mouse_up, между действиями — шаг delay
 * с фактическим интервалом. Печатные символы без Ctrl/Alt пишутся текстом по раскладке.
 * Чистая логика без Win32: тестируется отдельно.
 */
public final class Recorder {

    /** Интервал, с которого между действиями пишется delay, мс. Меньшие интервалы считаются одним действием. */
    static final long DELAY_MIN_MS = 10;
    /** Максимальная пауза в сценарии, мс: длинные паузы обрезаются. */
    static final long DELAY_CAP_MS = 5000;
    /** Минимальный интервал между точками пути курсора, мс (20 точек в секунду). */
    static final long MOVE_INTERVAL_MS = 50;

    /** Клавиши, которые пишутся именем. Имена совпадают с разделом 8.1 протокола. */
    static final Map<Integer, String> NAMED_KEYS = Map.ofEntries(
            Map.entry(0x0D, "Enter"), Map.entry(0x09, "Tab"), Map.entry(0x08, "Backspace"),
            Map.entry(0x1B, "Esc"), Map.entry(0x2E, "Delete"), Map.entry(0x2D, "Insert"),
            Map.entry(0x24, "Home"), Map.entry(0x23, "End"), Map.entry(0x21, "PageUp"), Map.entry(0x22, "PageDown"),
            Map.entry(0x20, "Space"),
            Map.entry(0x25, "Left"), Map.entry(0x26, "Up"), Map.entry(0x27, "Right"), Map.entry(0x28, "Down"));

    private final ScriptDraft draft = ScriptDraft.empty();
    private final StringBuilder textBuffer = new StringBuilder();
    /** Клавиши, нажатие которых записано и которые ещё не отпущены. */
    private final Set<String> keysDown = new LinkedHashSet<>();
    /** Кнопки мыши, нажатие которых записано и которые ещё не отпущены. */
    private final Set<String> buttonsDown = new LinkedHashSet<>();
    private long lastEventAt;
    private long lastMoveAt = Long.MIN_VALUE;
    private boolean active = true;

    /** Запись начата: окно и программа, которым принадлежит сценарий. */
    public Recorder(String appId, String process, long startedAt) {
        this.lastEventAt = startedAt;
        draft.setAppId(appId);
        int w = draft.add("wait_window");
        draft.set(w, "process", process);
        draft.set(w, "timeoutMs", "10000");
    }

    /** Нажатие кнопки мыши внутри окна: mouse_down с точкой в процентах. */
    public synchronized void mouseDown(String button, int screenX, int screenY, int left, int top, int width, int height, long at) {
        if (!active || !CoordinateMath.inside(screenX, screenY, left, top, width, height)) {
            return;
        }
        flushText();
        timer(at);
        double[] p = CoordinateMath.toPercent(screenX, screenY, left, top, width, height);
        int s = draft.add("mouse_down");
        draft.set(s, "button", button);
        draft.set(s, "x", String.valueOf(p[0]));
        draft.set(s, "y", String.valueOf(p[1]));
        buttonsDown.add(button);
        lastEventAt = at;
    }

    /**
     * Отпускание кнопки мыши. Пишется, если кнопка была нажата в записи, даже вне окна:
     * иначе кнопка осталась бы зажатой при воспроизведении. Точка зажимается в окно.
     */
    public synchronized void mouseUp(String button, int screenX, int screenY, int left, int top, int width, int height, long at) {
        if (!active || !buttonsDown.contains(button)) {
            return;
        }
        flushText();
        timer(at);
        double[] p = CoordinateMath.toPercent(screenX, screenY, left, top, width, height);
        int s = draft.add("mouse_up");
        draft.set(s, "button", button);
        draft.set(s, "x", String.valueOf(p[0]));
        draft.set(s, "y", String.valueOf(p[1]));
        buttonsDown.remove(button);
        lastEventAt = at;
    }

    /** Движение курсора внутри окна: путь записывается точками не чаще MOVE_INTERVAL_MS. */
    public synchronized void mouseMove(int screenX, int screenY, int left, int top, int width, int height, long at) {
        if (!active || !CoordinateMath.inside(screenX, screenY, left, top, width, height)) {
            return;
        }
        if (lastMoveAt != Long.MIN_VALUE && at - lastMoveAt < MOVE_INTERVAL_MS) {
            return;
        }
        flushText();
        timer(at);
        double[] p = CoordinateMath.toPercent(screenX, screenY, left, top, width, height);
        int move = draft.add("mouse_move");
        draft.set(move, "x", String.valueOf(p[0]));
        draft.set(move, "y", String.valueOf(p[1]));
        lastMoveAt = at;
        lastEventAt = at;
    }

    /** Нажатие клавиши без символа раскладки (совместимость: символ определяется по коду клавиши). */
    public synchronized void keyDown(int vk, boolean isShift, boolean isCtrl, boolean isAlt, long at) {
        keyDown(vk, 0, isShift, isCtrl, isAlt, at);
    }

    /**
     * Нажатие клавиши. Модификаторы и клавиши с именем пишутся key_down; печатный символ без Ctrl/Alt — в текст.
     * Автоповтор (клавиша уже зажата) не пишется.
     */
    public synchronized void keyDown(int vk, int unicode, boolean isShift, boolean isCtrl, boolean isAlt, long at) {
        if (!active) {
            return;
        }
        String name = nameOf(vk);
        // Печатный символ по раскладке без Ctrl/Alt идёт текстом, даже если клавиша имеет имя (буквы, цифры, пробел).
        // Буквы и цифры пишутся нажатиями клавиш (скан-коды), как Esc; текстом — только символы без клавиши.
        boolean printable = unicode >= 0x20 && !isCtrl && !isAlt && name == null;
        if (printable) {
            if (textBuffer.isEmpty()) {
                timer(at);
            }
            textBuffer.append((char) unicode);
            lastEventAt = at;
            return;
        }
        if (name == null || keysDown.contains(name)) {
            return;
        }
        flushText();
        timer(at);
        int k = draft.add("key_down");
        draft.set(k, "keys", name);
        keysDown.add(name);
        lastEventAt = at;
    }

    /** Отпускание клавиши: пишется только если её нажатие было записано. */
    public synchronized void keyUp(int vk, long at) {
        if (!active) {
            return;
        }
        String name = nameOf(vk);
        if (name == null || !keysDown.contains(name)) {
            return;
        }
        flushText();
        timer(at);
        int k = draft.add("key_up");
        draft.set(k, "keys", name);
        keysDown.remove(name);
        lastEventAt = at;
    }

    /**
     * Убирает нажатие клавиши, которое записано последним действием и было частью горячей клавиши остановки
     * (Alt+F7: Alt уже записан, F7 в запись не попадает). Если последнее действие другое — ничего не меняет.
     */
    public synchronized void dropTrailingKey(String name) {
        flushText();
        int n = draft.size();
        if (n < 2 || !keysDown.contains(name)) {
            return;
        }
        if (!"key_down".equals(draft.typeAt(n - 1)) || !name.equals(draft.get(n - 1, "keys"))) {
            return;
        }
        draft.remove(n - 1);
        keysDown.remove(name);
    }
    /**
     * Остановка записи. Зажатые клавиши и кнопки отпускаются, чтобы сценарий не оставлял их нажатыми.
     * Возвращает черновик.
     */
    public synchronized ScriptDraft stop(long at) {
        flushText();
        for (String name : new LinkedHashSet<>(keysDown)) {
            timer(at);
            int k = draft.add("key_up");
            draft.set(k, "keys", name);
            lastEventAt = at;
        }
        keysDown.clear();
        for (String button : new LinkedHashSet<>(buttonsDown)) {
            timer(at);
            int s = draft.add("mouse_up");
            draft.set(s, "button", button);
            lastEventAt = at;
        }
        buttonsDown.clear();
        active = false;
        return draft;
    }

    /** Имя сценария по времени начала записи. */
    public static String defaultName(LocalDateTime when) {
        return "Запись " + when.format(DateTimeFormatter.ofPattern("dd.MM HH:mm:ss"));
    }

    /** Идентификатор сценария по времени начала записи (латиница, допустим для файла). */
    public static String defaultId(LocalDateTime when) {
        return "rec-" + when.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
    }

    /** Число шагов, включая накопленный текст. */
    public synchronized int stepCount() {
        return draft.size() + (textBuffer.isEmpty() ? 0 : 1);
    }

    private void flushText() {
        if (textBuffer.isEmpty()) {
            return;
        }
        int t = draft.add("text");
        draft.set(t, "value", textBuffer.toString());
        textBuffer.setLength(0);
    }

    /** Шаг delay с фактическим интервалом от предыдущего события (обрезается до DELAY_CAP_MS). */
    private void timer(long at) {
        long gap = at - lastEventAt;
        if (gap >= DELAY_MIN_MS) {
            int d = draft.add("delay");
            draft.set(d, "ms", String.valueOf(Math.min(gap, DELAY_CAP_MS)));
        }
    }

    /** Модификатор: Ctrl, Alt, Shift, Win. */
    static boolean isModifierName(String name) {
        return "Ctrl".equals(name) || "Alt".equals(name) || "Shift".equals(name) || "Win".equals(name);
    }

    /** Имя клавиши для протокола, или null, если клавиша не записывается по имени. */
    static String nameOf(int vk) {
        String named = NAMED_KEYS.get(vk);
        if (named != null) {
            return named;
        }
        if (vk == 0x10 || vk == 0xA0 || vk == 0xA1) return "Shift";
        if (vk == 0x11 || vk == 0xA2 || vk == 0xA3) return "Ctrl";
        if (vk == 0x12 || vk == 0xA4 || vk == 0xA5) return "Alt";
        if (vk == 0x5B || vk == 0x5C) return "Win";
        if (vk >= 0x30 && vk <= 0x39) return String.valueOf((char) vk);
        if (vk >= 0x41 && vk <= 0x5A) return String.valueOf((char) vk).toLowerCase(java.util.Locale.ROOT);
        if (vk >= 0x70 && vk <= 0x7B) return "F" + (vk - 0x70 + 1);
        return null;
    }
}
