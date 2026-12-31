package ru.pult.pc.scripts;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Черновик сценария редактора (этап 6): JSON, проверка, перемещение, смена типа. */
class ScriptDraftTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private ScriptDraft valid() {
        ScriptDraft d = ScriptDraft.empty();
        d.setScriptId("notepad-hi");
        d.setAppId("notepad");
        d.setName("Привет в Блокноте");
        int w = d.add("wait_window");
        d.set(w, "process", "Notepad");
        d.set(w, "timeoutMs", "5000");
        int t = d.add("text");
        d.set(t, "value", "Привет");
        return d;
    }

    @Test
    void validDraftHasNoErrors() {
        assertEquals(List.of(), valid().validate(mapper));
    }

    @Test
    void jsonRoundTripKeepsSteps() throws Exception {
        ScriptDraft d = valid();
        Script back = Script.parse(mapper, mapper.writeValueAsString(d.toJson(mapper)));
        assertEquals("notepad-hi", back.scriptId());
        assertEquals(2, back.steps().size());
        assertEquals("wait_window", back.steps().get(0).type());
        assertEquals(Integer.valueOf(5000), back.steps().get(0).timeoutMs());
        assertEquals("Привет", back.steps().get(1).value());
    }

    @Test
    void draftFromLoadedScriptKeepsCoordinates() throws Exception {
        ScriptDraft d = ScriptDraft.empty();
        d.setScriptId("paint-click");
        d.setAppId("mspaint");
        d.setName("Щелчок");
        int w = d.add("wait_window");
        d.set(w, "process", "mspaint");
        int m = d.add("mouse_move");
        d.set(m, "x", "50.5");
        d.set(m, "y", "25");
        Script loaded = Script.parse(mapper, mapper.writeValueAsString(d.toJson(mapper)));
        ScriptDraft again = ScriptDraft.from(loaded);
        assertEquals("50.5", again.get(1, "x"));
        assertEquals("25.0", again.get(1, "y"));
        assertEquals(List.of(), again.validate(mapper));
    }

    @Test
    void missingIdAppAndNameAreReported() {
        ScriptDraft d = valid();
        d.setScriptId("");
        d.setAppId("");
        d.setName("");
        List<String> errors = d.validate(mapper);
        assertTrue(errors.contains("Не задан идентификатор сценария"));
        assertTrue(errors.contains("Не выбрана программа"));
        assertTrue(errors.contains("Не задано название сценария"));
    }

    @Test
    void badScriptIdRejected() {
        ScriptDraft d = valid();
        d.setScriptId("Notepad Hi");
        assertTrue(d.validate(mapper).stream().anyMatch(e -> e.startsWith("Идентификатор")));
    }

    @Test
    void nonNumericFieldReportedWithStepNumber() {
        ScriptDraft d = valid();
        int m = d.add("mouse_move");
        d.set(m, "x", "половина");
        d.set(m, "y", "10");
        assertTrue(d.validate(mapper).contains("Шаг 3: поле x должно быть числом"));
    }

    @Test
    void validatorErrorsComeFromProtocolRules() {
        ScriptDraft d = valid();
        int w = d.add("wait_window");
        d.set(w, "process", "");
        d.set(w, "title", "");
        // wait_window без process и title — ошибка протокола, а не формы
        assertFalse(d.validate(mapper).isEmpty());
    }

    @Test
    void moveSwapsAndRejectsOutOfRange() {
        ScriptDraft d = valid();
        assertEquals("text", d.typeAt(1));
        assertTrue(d.move(1, -1));
        assertEquals("text", d.typeAt(0));
        assertFalse(d.move(0, -1));
        assertFalse(d.move(1, 1));
    }

    @Test
    void removeShrinksList() {
        ScriptDraft d = valid();
        d.remove(0);
        assertEquals(1, d.size());
        assertEquals("text", d.typeAt(0));
    }

    @Test
    void changeTypeKeepsOnlyFieldsOfNewType() {
        ScriptDraft d = valid();
        d.changeType(0, "mouse_move");
        assertEquals("mouse_move", d.typeAt(0));
        assertEquals("", d.get(0, "process"));
        d.set(0, "x", "10");
        d.changeType(0, "wait_pixel");
        assertEquals("10", d.get(0, "x"));
    }

    @Test
    void fileNameFromId() {
        assertEquals("notepad-hi.json", valid().fileName());
    }
}