package ru.pult.pc.scripts;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Все типы шагов редактора должны проходить валидатор (версия 1.16: mouse_down, mouse_up, key_down, key_up). */
class StepTypesConsistencyTest {

    @Test
    void everyEditorTypeIsAKnownProtocolType() {
        for (String type : ScriptDraft.TYPES) {
            assertTrue(Script.STEP_TYPES.contains(type), "тип редактора отсутствует в протоколе: " + type);
        }
    }

    @Test
    void recordedSequenceWithPressAndReleaseIsValid() {
        ScriptDraft d = ScriptDraft.empty();
        d.setScriptId("rec-check");
        d.setAppId("app-1");
        d.setName("Проверка");
        int w = d.add("wait_window");
        d.set(w, "process", "Notepad");
        int k = d.add("key_down");
        d.set(k, "keys", "Ctrl");
        int c = d.add("key_down");
        d.set(c, "keys", "c");
        int c2 = d.add("key_up");
        d.set(c2, "keys", "c");
        int k2 = d.add("key_up");
        d.set(k2, "keys", "Ctrl");
        int m = d.add("mouse_down");
        d.set(m, "button", "left");
        d.set(m, "x", "50");
        d.set(m, "y", "50");
        int mu = d.add("mouse_up");
        d.set(mu, "button", "left");
        List<String> errors = d.validate(new com.fasterxml.jackson.databind.ObjectMapper());
        assertEquals(List.of(), errors, "записанная последовательность проходит проверку");
    }
}