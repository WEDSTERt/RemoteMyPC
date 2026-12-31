package ru.pult.pc.combos;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Комбинации (версия 1.17): проверка шагов, исполнитель, хранилище. */
class ComboTest {

    @TempDir
    Path dir;

    private static Combo.Step launch(String app) { return new Combo.Step("launch", app, null, null); }
    private static Combo.Step tray(String app) { return new Combo.Step("tray", app, null, null); }
    private static Combo.Step script(String app, String sc) { return new Combo.Step("script", app, sc, null); }
    private static Combo.Step delay(int ms) { return new Combo.Step("delay", null, null, ms); }

    @Test
    void validComboHasNoErrors() {
        Combo c = new Combo("combo-1", "Запуск", List.of(launch("notepad"), delay(10_000), script("notepad", "hello")));
        assertEquals(List.of(), c.validate());
    }

    @Test
    void emptyComboAndMissingFieldsReported() {
        assertTrue(new Combo("c", "X", List.of()).validate().contains("В комбинации нет шагов"));
        Combo c = new Combo("c", "X", List.of(new Combo.Step("launch", null, null, null), script("app", null)));
        List<String> errors = c.validate();
        assertTrue(errors.contains("шаг 1: не выбрана программа"));
        assertTrue(errors.contains("шаг 2: не выбран сценарий"));
    }

    @Test
    void delayOutOfRangeRejected() {
        assertFalse(new Combo("c", "X", List.of(delay(-1))).validate().isEmpty());
        assertFalse(new Combo("c", "X", List.of(delay(Combo.MAX_DELAY_MS + 1))).validate().isEmpty());
        assertTrue(new Combo("c", "X", List.of(delay(0))).validate().isEmpty());
    }

    @Test
    void unknownStepTypeRejected() {
        Combo c = new Combo("c", "X", List.of(new Combo.Step("click", "a", null, null)));
        assertTrue(c.validate().contains("шаг 1: неизвестный тип шага"));
    }

    @Test
    void runnerExecutesStepsInOrder() throws Exception {
        List<String> calls = new ArrayList<>();
        ComboRunner.Actions actions = new ComboRunner.Actions() {
            public boolean launch(String app) { calls.add("launch:" + app); return true; }
            public boolean restoreFromTray(String app) { calls.add("tray:" + app); return true; }
            public boolean runScript(String sc, String app) { calls.add("script:" + sc + "@" + app); return true; }
        };
        ComboRunner runner = new ComboRunner(actions, msg -> { });
        boolean ok = runner.run(new Combo("c", "X", List.of(launch("a"), delay(0), script("a", "s"), tray("b"))));
        assertTrue(ok);
        assertEquals(List.of("launch:a", "script:s@a", "tray:b"), calls);
    }

    @Test
    void skippedStepDoesNotStopCombo() throws Exception {
        List<String> calls = new ArrayList<>();
        ComboRunner.Actions actions = new ComboRunner.Actions() {
            public boolean launch(String app) { calls.add("launch:" + app); return true; }
            public boolean restoreFromTray(String app) { calls.add("tray:" + app); return false; } // окна в трее нет
            public boolean runScript(String sc, String app) { calls.add("script:" + sc); return true; }
        };
        ComboRunner runner = new ComboRunner(actions, msg -> { });
        boolean ok = runner.run(new Combo("c", "X", List.of(tray("a"), script("a", "s"))));
        assertFalse(ok, "итог — не все шаги выполнены");
        assertEquals(List.of("tray:a", "script:s"), calls, "следующий шаг выполнен несмотря на пропуск");
    }

    @Test
    void stopSkipsRemainingSteps() throws Exception {
        List<String> calls = new ArrayList<>();
        ComboRunner[] holder = new ComboRunner[1];
        ComboRunner.Actions actions = new ComboRunner.Actions() {
            public boolean launch(String app) { calls.add("launch:" + app); holder[0].stop(); return true; }
            public boolean restoreFromTray(String app) { calls.add("tray:" + app); return true; }
            public boolean runScript(String sc, String app) { calls.add("script:" + sc); return true; }
        };
        holder[0] = new ComboRunner(actions, msg -> { });
        boolean ok = holder[0].run(new Combo("c", "X", List.of(launch("a"), tray("b"))));
        assertFalse(ok);
        assertEquals(List.of("launch:a"), calls);
    }

    @Test
    void storeRoundTripAndDelete() throws Exception {
        ComboStore store = new ComboStore(dir, new ObjectMapper());
        Combo c = new Combo("combo-1", "Тест", List.of(launch("a"), delay(10_000), script("a", "s"), tray("b")));
        store.save(c);
        Combo back = store.find("combo-1").orElseThrow();
        assertEquals("Тест", back.name());
        assertEquals(4, back.steps().size());
        assertEquals(10_000, back.steps().get(1).ms());
        assertEquals(1, store.all().size());
        store.delete("combo-1");
        assertTrue(store.all().isEmpty());
    }

    @Test
    void storeRefusesInvalidCombo() throws Exception {
        ComboStore store = new ComboStore(dir, new ObjectMapper());
        assertThrows(java.io.IOException.class, () -> store.save(new Combo("c", "X", List.of())));
    }
}
