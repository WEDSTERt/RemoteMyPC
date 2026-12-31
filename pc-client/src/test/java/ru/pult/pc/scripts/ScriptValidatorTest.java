package ru.pult.pc.scripts;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Валидация сценариев по разделу 8 протокола и разбор JSON. */
class ScriptValidatorTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private Script parse(String steps) {
        return Script.parse(mapper, "{\"scriptId\":\"s\",\"appId\":\"a\",\"name\":\"n\",\"steps\":[" + steps + "]}");
    }

    private List<String> errors(String steps) {
        return ScriptValidator.validate(parse(steps));
    }

    @Test
    void exampleFromProtocolIsValid() {
        // Пример из раздела 8 протокола: launch → wait_window → focus → text → key.
        String json = """
                {"scriptId":"notepad-hello","appId":"notepad","name":"Написать приветствие",
                 "steps":[
                   {"type":"launch"},
                   {"type":"wait_window","process":"notepad.exe","timeoutMs":10000},
                   {"type":"focus"},
                   {"type":"text","value":"Привет!"},
                   {"type":"key","keys":"Ctrl+S"}
                 ]}
                """;
        assertTrue(ScriptValidator.validate(Script.parse(mapper, json)).isEmpty());
    }

    @Test
    void inputBeforeWaitWindowIsRejected() {
        // Требование раздела 8.1: ввод после одного launch запрещён.
        List<String> errs = errors("{\"type\":\"launch\"},{\"type\":\"text\",\"value\":\"x\"}");
        assertTrue(errs.stream().anyMatch(e -> e.contains("нет целевого окна")), errs.toString());
    }

    @Test
    void focusAndPixelAlsoNeedWindow() {
        assertFalse(errors("{\"type\":\"focus\"}").isEmpty());
        assertFalse(errors("{\"type\":\"mouse_move\",\"x\":1,\"y\":1}").isEmpty());
        assertFalse(errors("{\"type\":\"wait_pixel\",\"x\":1,\"y\":1,\"color\":\"#FFFFFF\"}").isEmpty());
    }

    @Test
    void waitWindowWithoutSelectorIsRejected() {
        assertTrue(errors("{\"type\":\"wait_window\"}").stream().anyMatch(e -> e.contains("process или title")));
    }

    @Test
    void percentCoordinatesOutOfRangeRejected() {
        String steps = "{\"type\":\"wait_window\",\"process\":\"p\"},{\"type\":\"mouse_move\",\"x\":101,\"y\":50}";
        assertTrue(errors(steps).stream().anyMatch(e -> e.contains("вне диапазона 0–100")));
    }

    @Test
    void reservedStopHotkeyForbiddenInKeyStep() {
        String steps = "{\"type\":\"wait_window\",\"process\":\"p\"},{\"type\":\"key\",\"keys\":\"Ctrl+Alt+F12\"}";
        assertTrue(errors(steps).stream().anyMatch(e -> e.contains("зарезервирована")));
    }

    @Test
    void unknownKeyRejectedAndModifierOrderChecked() {
        String steps = "{\"type\":\"wait_window\",\"process\":\"p\"}";
        assertFalse(errors(steps + ",{\"type\":\"key\",\"keys\":\"Ctrl+Foo\"}").isEmpty());
        assertFalse(errors(steps + ",{\"type\":\"key\",\"keys\":\"S+Ctrl\"}").isEmpty());
    }

    @Test
    void validKeysAccepted() {
        String steps = "{\"type\":\"wait_window\",\"process\":\"p\"}";
        assertTrue(errors(steps + ",{\"type\":\"key\",\"keys\":\"Ctrl+Shift+S\"}").isEmpty());
        assertTrue(errors(steps + ",{\"type\":\"key\",\"keys\":\"F5\"}").isEmpty());
        assertTrue(errors(steps + ",{\"type\":\"key\",\"keys\":\"Enter\"}").isEmpty());
    }

    @Test
    void textLongerThan1000Rejected() {
        String longText = "a".repeat(1001);
        String steps = "{\"type\":\"wait_window\",\"process\":\"p\"},{\"type\":\"text\",\"value\":\"" + longText + "\"}";
        assertTrue(errors(steps).stream().anyMatch(e -> e.contains("1000")));
    }

    @Test
    void delayRangeChecked() {
        assertFalse(errors("{\"type\":\"delay\",\"ms\":70000}").isEmpty());
        assertTrue(errors("{\"type\":\"wait_window\",\"process\":\"p\"},{\"type\":\"delay\",\"ms\":500}").isEmpty());
    }

    @Test
    void unknownStepTypeRejected() {
        assertFalse(errors("{\"type\":\"run_shell\"}").isEmpty());
    }

    @Test
    void emptyScriptRejected() {
        assertFalse(errors("").isEmpty());
    }

    @Test
    void malformedJsonFailsToParse() {
        assertThrows(IllegalArgumentException.class, () -> Script.parse(mapper, "не json"));
    }

    @Test
    void missingRequiredFieldsFailToParse() {
        assertThrows(IllegalArgumentException.class,
                () -> Script.parse(mapper, "{\"scriptId\":\"s\",\"steps\":[]}"));
    }
}
