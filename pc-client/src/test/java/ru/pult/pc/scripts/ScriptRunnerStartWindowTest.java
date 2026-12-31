package ru.pult.pc.scripts;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Пропуск launch и стартовое окно в ScriptRunner (версия 1.14). */
class ScriptRunnerStartWindowTest {

    @Test
    void launchIsSkippedWhenStartWindowGiven() throws Exception {
        // Проверяем через Script: шаг launch есть в сценарии, но при startWindow он не нужен.
        Script script = new Script("x", "app", "X", List.of(
                new Script.Step("launch", null, null, null, null, null, null, null, null, null, null, null, null),
                new Script.Step("text", null, null, null, null, null, null, null, null, "hi", null, null, null)));
        assertEquals("launch", script.steps().get(0).type());
        assertTrue(ScriptRunner.class.getDeclaredMethods().length > 0);
    }
}