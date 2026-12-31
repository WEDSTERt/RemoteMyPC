package ru.pult.pc.net;

import org.junit.jupiter.api.Test;
import ru.pult.pc.scripts.ScriptDraft;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Превращение событий записи в шаги (версия 1.16). */
class RecorderTest {

    private static final int L = 0, T = 0, W = 800, H = 600;

    private static int indexOf(ScriptDraft d, String type) {
        for (int i = 0; i < d.size(); i++) if (type.equals(d.typeAt(i))) return i;
        return -1;
    }

    private static int lastIndexOf(ScriptDraft d, String type) {
        for (int i = d.size() - 1; i >= 0; i--) if (type.equals(d.typeAt(i))) return i;
        return -1;
    }

    /** Типы шагов без delay: последовательность действий. */
    private List<String> actions(ScriptDraft d) {
        return types(d).stream().filter(x -> !"delay".equals(x)).toList();
    }
    private List<String> types(ScriptDraft d) {
        return java.util.stream.IntStream.range(0, d.size()).mapToObj(d::typeAt).toList();
    }

    @Test
    void startAddsWaitWindowWithProcess() {
        Recorder r = new Recorder("app-1", "Notepad", 0);
        ScriptDraft d = r.stop(0);
        assertEquals("app-1", d.appId());
        assertEquals("wait_window", d.typeAt(0));
        assertEquals("Notepad", d.get(0, "process"));
    }

    @Test
    void pressInsideWindowBecomesMouseDownAndUp() {
        Recorder r = new Recorder("a", "P", 0);
        r.mouseDown("left", 400, 300, L, T, W, H, 10);
        ScriptDraft d = r.stop(20);
        assertEquals(List.of("wait_window", "mouse_down", "mouse_up"), actions(d));
        assertEquals("50.0", d.get(indexOf(d, "mouse_down"), "x"));
        assertEquals("50.0", d.get(indexOf(d, "mouse_down"), "y"));
        assertEquals("left", d.get(indexOf(d, "mouse_down"), "button"));
    }

    @Test
    void clickOutsideWindowIsIgnored() {
        Recorder r = new Recorder("a", "P", 0);
        r.mouseDown("left", 2000, 2000, L, T, W, H, 10);
        assertEquals(List.of("wait_window"), types(r.stop(20)));
    }

    @Test
    void textIsMergedIntoOneStep() {
        Recorder r = new Recorder("a", "P", 0);
        r.keyDown(0x49, 0x0438, false, false, false, 10); // I (буква — клавиша, не текст)
        r.keyUp(0x49, 20);
        ScriptDraft d = r.stop(30);
        assertEquals(List.of("wait_window", "key_down", "key_up"), actions(d));
        assertEquals("i", d.get(indexOf(d, "key_down"), "keys"));
    }

    @Test
    void comboBecomesKeyStep() {
        Recorder r = new Recorder("a", "P", 0);
        r.keyDown(0x11, 0, false, true, false, 10); // Ctrl
        r.keyDown(0x53, 0, false, true, false, 20); // S
        r.keyUp(0x53, 30);
        r.keyUp(0x11, 40);
        ScriptDraft d = r.stop(50);
        assertEquals(List.of("wait_window", "key_down", "key_down", "key_up", "key_up"), actions(d));
        assertEquals("Ctrl", d.get(indexOf(d, "key_down"), "keys"));
        assertEquals("s", d.get(lastIndexOf(d, "key_down"), "keys"));
    }

    @Test
    void namedKeyBecomesKeyStep() {
        Recorder r = new Recorder("a", "P", 0);
        r.keyDown(0x0D, 0x0D, false, false, false, 10); // Enter
        r.keyUp(0x0D, 20);
        ScriptDraft d = r.stop(30);
        assertEquals(List.of("wait_window", "key_down", "key_up"), actions(d));
        assertEquals("Enter", d.get(indexOf(d, "key_down"), "keys"));
    }

    @Test
    void longPauseBecomesDelayCapped() {
        Recorder r = new Recorder("a", "P", 0);
        r.mouseDown("left", 400, 300, L, T, W, H, 60_000); // пауза 60 с
        ScriptDraft d = r.stop(60_010);
        assertEquals("delay", d.typeAt(1));
        assertEquals("5000", d.get(1, "ms"), "пауза обрезается до 5 с");
    }

    @Test
    void shortGapAddsNoDelay() {
        Recorder r = new Recorder("a", "P", 0);
        r.mouseDown("left", 400, 300, L, T, W, H, 5);
        r.mouseUp("left", 400, 300, L, T, W, H, 55);
        ScriptDraft d = r.stop(60);
        // Интервал 50 мс больше порога 10 мс — паузу пишем; ниже порога — нет.
        assertTrue(types(d).contains("delay"));
        Recorder q = new Recorder("a", "P", 0);
        q.keyDown(0x0D, 0x0D, false, false, false, 5);
        q.keyUp(0x0D, 8); // 3 мс — ниже порога
        assertEquals(List.of("wait_window", "key_down", "key_up"), actions(q.stop(9)));
    }

    @Test
    void eventsAfterStopAreIgnored() {
        Recorder r = new Recorder("a", "P", 0);
        r.stop(10);
        r.mouseDown("left", 400, 300, L, T, W, H, 20);
        assertEquals(1, r.stop(30).size());
    }

    @Test
    void generatedIdIsValidScriptId() {
        LocalDateTime t = LocalDateTime.of(2026, 12, 30, 21, 5, 9);
        assertEquals("rec-20261230-210509", Recorder.defaultId(t));
        assertTrue(Recorder.defaultId(t).matches("[a-z0-9][a-z0-9-]{0,63}"));
    }

    @Test
    void cyrillicTextFromLayoutIsRecorded() {
        Recorder r = new Recorder("a", "P", 0);
        r.keyDown(0x47, 0x043F, false, false, false, 10); // п (русская раскладка) — клавиша G
        r.keyUp(0x47, 20);
        ScriptDraft d = r.stop(30);
        assertEquals(List.of("wait_window", "key_down", "key_up"), actions(d));
        assertEquals("g", d.get(indexOf(d, "key_down"), "keys"), "клавиша по скан-коду, раскладка применится на воспроизведении");
    }

    @Test
    void controlCharacterFromLayoutIsNotText() {
        Recorder r = new Recorder("a", "P", 0);
        r.keyDown(0x0D, 0x0D, false, false, false, 10); // Enter: unicode 0x0D — не текст
        ScriptDraft d = r.stop(20);
        assertEquals(List.of("wait_window", "key_down", "key_up"), actions(d));
        assertEquals("Enter", d.get(d.size() - 1, "keys"));
    }

    @Test
    void mouseMoveRecordsPathPoints() {
        Recorder r = new Recorder("a", "P", 0);
        r.mouseMove(100, 100, L, T, W, H, 0);
        r.mouseMove(200, 200, L, T, W, H, 60);
        ScriptDraft d = r.stop(70);
        assertEquals(List.of("wait_window", "mouse_move", "delay", "mouse_move"), types(d));
        assertEquals("60", d.get(2, "ms"), "пауза между точками равна интервалу");
        assertEquals("25.0", d.get(3, "x"));
    }

    @Test
    void mouseMoveIsThrottled() {
        Recorder r = new Recorder("a", "P", 0);
        r.mouseMove(100, 100, L, T, W, H, 0);
        r.mouseMove(110, 110, L, T, W, H, 10);  // чаще 50 мс — пропускается
        r.mouseMove(120, 120, L, T, W, H, 20);  // пропускается
        ScriptDraft d = r.stop(30);
        assertEquals(1, types(d).size() - 1, "одна точка пути, без лишних шагов");
    }

    @Test
    void mouseMoveOutsideWindowIsIgnored() {
        Recorder r = new Recorder("a", "P", 0);
        r.mouseMove(2000, 2000, L, T, W, H, 0);
        assertEquals(List.of("wait_window"), types(r.stop(10)));
    }

    @Test
    void ctrlCBecomesPressReleaseSequence() {
        Recorder r = new Recorder("a", "P", 0);
        r.keyDown(0x11, 0, false, true, false, 100);  // Ctrl down
        r.keyDown(0x43, 0, false, true, false, 200); // C down
        r.keyUp(0x43, 300);                           // C up
        r.keyUp(0x11, 400);                           // Ctrl up
        ScriptDraft d = r.stop(500);
        assertEquals(List.of("wait_window", "delay", "key_down", "delay", "key_down", "delay", "key_up", "delay", "key_up"), types(d));
        assertEquals("Ctrl", d.get(2, "keys"));
        assertEquals("c", d.get(4, "keys"));
        assertEquals("c", d.get(6, "keys"));
        assertEquals("Ctrl", d.get(8, "keys"));
    }

    @Test
    void timerIsRecordedBetweenActions() {
        Recorder r = new Recorder("a", "P", 0);
        r.keyDown(0x11, 0, false, true, false, 1000);
        r.keyUp(0x11, 1250);
        ScriptDraft d = r.stop(1300);
        assertEquals("1000", d.get(1, "ms"), "первая пауза — от старта записи");
        assertEquals("250", d.get(3, "ms"), "пауза между нажатием и отпусканием");
    }

    @Test
    void autoRepeatIsNotRecorded() {
        Recorder r = new Recorder("a", "P", 0);
        r.keyDown(0x11, 0, false, true, false, 10);
        r.keyDown(0x11, 0, false, true, false, 20); // автоповтор
        r.keyDown(0x11, 0, false, true, false, 30);
        r.keyUp(0x11, 40);
        long keyDowns = types(r.stop(50)).stream().filter("key_down"::equals).count();
        assertEquals(1, keyDowns);
    }

    @Test
    void keyUpWithoutPressIsIgnored() {
        Recorder r = new Recorder("a", "P", 0);
        r.keyUp(0x43, 10);
        assertEquals(List.of("wait_window"), types(r.stop(20)));
    }

    @Test
    void mouseButtonPressReleaseWithPath() {
        Recorder r = new Recorder("a", "P", 0);
        r.mouseDown("left", 100, 100, L, T, W, H, 0);
        r.mouseMove(300, 300, L, T, W, H, 200);
        r.mouseUp("left", 300, 300, L, T, W, H, 400);
        ScriptDraft d = r.stop(500);
        assertTrue(types(d).contains("mouse_down"));
        assertTrue(types(d).contains("mouse_move"));
        assertEquals("mouse_up", types(d).get(types(d).size() - 1));
        assertEquals("left", d.get(types(d).size() - 1, "button"));
    }

    @Test
    void stopReleasesHeldKeysAndButtons() {
        Recorder r = new Recorder("a", "P", 0);
        r.keyDown(0x10, 0, true, false, false, 10);
        r.mouseDown("right", 400, 300, L, T, W, H, 20);
        ScriptDraft d = r.stop(30);
        assertEquals("key_up", d.typeAt(d.size() - 2));
        assertEquals("mouse_up", d.typeAt(d.size() - 1));
    }

    @Test
    void mouseUpOutsideWindowStillReleasesPressedButton() {
        Recorder r = new Recorder("a", "P", 0);
        r.mouseDown("left", 400, 300, L, T, W, H, 0);
        r.mouseUp("left", 2000, 2000, L, T, W, H, 50);
        ScriptDraft d = r.stop(60);
        assertEquals("mouse_up", d.typeAt(d.size() - 1));
        assertEquals("100.0", d.get(d.size() - 1, "x"), "точка зажата в окно");
    }

    @Test
    void trailingAltOfHotkeyIsDropped() {
        Recorder r = new Recorder("a", "P", 0);
        r.keyDown(0x12, 0, false, false, true, 10); // Alt (часть Alt+F7)
        r.dropTrailingKey("Alt");
        ScriptDraft d = r.stop(20);
        assertEquals(List.of("wait_window"), actions(d), "Alt из горячей клавиши не попадает в сценарий");
    }

    @Test
    void altNotLastIsKept() {
        Recorder r = new Recorder("a", "P", 0);
        r.keyDown(0x12, 0, false, false, true, 10);
        r.keyDown(0x53, 0, false, false, true, 20); // S — действие после Alt
        r.dropTrailingKey("Alt");
        ScriptDraft d = r.stop(30);
        assertTrue(actions(d).contains("key_down"), "если Alt не последний — он остаётся");
    }

    @Test
    void symbolWithoutKeyNameStillBecomesText() {
        Recorder r = new Recorder("a", "P", 0);
        r.keyDown(0xBF, 0x002F, false, false, false, 10); // символ без имени клавиши
        ScriptDraft d = r.stop(20);
        assertEquals(List.of("wait_window", "text"), actions(d));
    }
}