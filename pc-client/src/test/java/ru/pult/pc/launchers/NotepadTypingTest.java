package ru.pult.pc.launchers;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import ru.pult.pc.input.Win32Input;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Интеграционный тест (версия 1.17): открывает Блокнот, пишет в него текст и проверяет содержимое окна.
 * Требует интерактивного рабочего стола. Если Блокнот уже открыт — тест пропускается,
 * чтобы не закрыть чужие окна. Закрывается только процесс, открытый тестом.
 */
@EnabledOnOs(OS.WINDOWS)
class NotepadTypingTest {

    private static final String TEXT = "hello test 123";

    @Test
    void opensNotepadTypesTextAndTextIsInWindow() throws Exception {
        Assumptions.assumeTrue(WindowList.openWindows().stream()
                .noneMatch(w -> w.process().equalsIgnoreCase("Notepad")),
                "Блокнот уже открыт — тест пропущен, чтобы не трогать чужие окна");

        new ProcessBuilder("notepad.exe").start();
        WindowList.WindowInfo window = waitForNotepad(10_000);
        Assumptions.assumeTrue(window != null, "окно Блокнота не появилось");
        int pid = WindowList.pidOf(window.handle());
        try {
            WindowList.restore(window.handle());
            Thread.sleep(300);
            Win32Input.text(TEXT);
            String content = readContent(pid, 5_000);
            assertTrue(content.contains(TEXT), "в окне Блокнота должен быть текст «" + TEXT + "», а там: " + content);
        } finally {
            WindowList.killProcessTree(pid);
        }
    }

    /** Ждёт окно процесса Notepad, которое появится после запуска. */
    private static WindowList.WindowInfo waitForNotepad(long timeoutMs) throws InterruptedException {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            for (WindowList.WindowInfo w : WindowList.openWindows()) {
                if (w.process().equalsIgnoreCase("Notepad")) {
                    return w;
                }
            }
            Thread.sleep(200);
        }
        return null;
    }

    /** Текст области редактирования через UI Automation (PowerShell, в закодированном виде). */
    private static String readContent(int pid, long timeoutMs) throws Exception {
        String script = String.join("\n",
                "Add-Type -AssemblyName UIAutomationClient",
                "Add-Type -AssemblyName UIAutomationTypes",
                "$pid2 = " + pid,
                "$cond = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::ProcessIdProperty, $pid2)",
                "$win = [System.Windows.Automation.AutomationElement]::RootElement.FindFirst([System.Windows.Automation.TreeScope]::Children, $cond)",
                "if (-not $win) { exit 3 }",
                "$docCond = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::ControlTypeProperty, [System.Windows.Automation.ControlType]::Document)",
                "$doc = $win.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $docCond)",
                "if (-not $doc) { exit 4 }",
                "$pat = $doc.GetCurrentPattern([System.Windows.Automation.TextPattern]::Pattern)",
                "Write-Output $pat.DocumentRange.GetText(-1)");
        String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
        long end = System.currentTimeMillis() + timeoutMs;
        String last = "";
        while (System.currentTimeMillis() < end) {
            Process p = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive",
                    "-EncodedCommand", encoded).redirectErrorStream(true).start();
            last = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            p.waitFor();
            if (last.contains("hello") || last.contains(TEXT)) {
                return last;
            }
            Thread.sleep(300);
        }
        return last;
    }
}
