package ru.pult.pc.launchers;

import ru.pult.pc.net.WindowController;
import ru.pult.pc.storage.AppRegistry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Управление окнами программ через PowerShell и user32 (этап 3, docs/protocol.md, раздел 4.5–4.6).
 *
 * Поиск окна:
 *   - startmenu/manual — по имени exe из exePath;
 *   - store — по имени процесса из AUMID (известные пакеты) или по заголовку окна.
 * Вывод вперёд — SetForegroundWindow после ShowWindow(SW_RESTORE), потому что
 * WScript.Shell.AppActivate по Id не работает для окон Store.
 * Закрытие — CloseMainWindow (WM_CLOSE главному окну), при force — Stop-Process.
 */
public final class PowerShellWindowController implements WindowController {

    private static final Logger LOG = Logger.getLogger(PowerShellWindowController.class.getName());

    /** Известные AUMID-пакеты и процессы, которые они запускают. Дополняется по мере проверки. */
    static final Map<String, String> KNOWN_STORE_PROCESSES = Map.of(
            "Microsoft.WindowsNotepad", "Notepad",
            "Microsoft.WindowsCalculator", "CalculatorApp",
            "Microsoft.Paint", "mspaint");

    /**
     * Вывод окна вперёд. Голый SetForegroundWindow из фонового процесса Windows игнорирует,
     * поэтому фокус передаётся через AttachThreadInput к потоку текущего переднего окна.
     */
    private static final String USER32 = """
            using System;
            using System.Runtime.InteropServices;
            public static class PultWin {
              [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr hWnd);
              [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr hWnd, int nCmdShow);
              [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
              [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr hWnd, IntPtr pid);
              [DllImport("user32.dll")] public static extern bool AttachThreadInput(uint idAttach, uint idAttachTo, bool fAttach);
              [DllImport("user32.dll")] public static extern bool BringWindowToTop(IntPtr hWnd);
              [DllImport("kernel32.dll")] public static extern uint GetCurrentThreadId();
              public static bool Focus(IntPtr target) {
                IntPtr fg = GetForegroundWindow();
                uint fgThread = GetWindowThreadProcessId(fg, IntPtr.Zero);
                uint myThread = GetCurrentThreadId();
                bool attached = false;
                if (fgThread != myThread) { attached = AttachThreadInput(myThread, fgThread, true); }
                ShowWindow(target, 9);
                BringWindowToTop(target);
                bool ok = SetForegroundWindow(target);
                if (attached) { AttachThreadInput(myThread, fgThread, false); }
                return ok;
              }
            }
            """;

    @Override
    public boolean focusIfRunning(AppRegistry.App app) {
        String process = processNameOf(app);
        if (process == null) {
            return false;
        }
        try {
            String script = addType()
                    + "$w = Get-Process -Name '" + process + "' -ErrorAction SilentlyContinue"
                    + " | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1;"
                    + "if (-not $w) { Write-Output 'none'; exit }"
                    + "[PultWin]::Focus($w.MainWindowHandle) | Out-Null;"
                    + "if ([PultWin]::GetForegroundWindow().ToInt64() -eq $w.MainWindowHandle.ToInt64()) { Write-Output 'focused' } else { Write-Output 'failed' }";
            return lastLine(run(script)).equals("focused");
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Не удалось вывести окно программы " + app.appId(), e);
            return false;
        }
    }

    @Override
    public void focusAfterLaunch(AppRegistry.App app) {
        String process = processNameOf(app);
        if (process == null) {
            return;
        }
        try {
            // Ждём до 10 секунд, пока у процесса появится окно, и выводим его вперёд.
            // Окно появляется не сразу, и Windows может вернуть фокус прежней программе (например,
            // Docker Desktop) уже после первого вывода вперёд. Поэтому выводим повторно, пока окно
            // не окажется активным: проверка по дескриптору, до 5 попыток с паузой.
            String script = addType()
                    + "$deadline = (Get-Date).AddSeconds(10);"
                    + "$w = $null;"
                    + "while ((Get-Date) -lt $deadline -and -not $w) {"
                    + " $w = Get-Process -Name '" + process + "' -ErrorAction SilentlyContinue"
                    + " | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1;"
                    + " if (-not $w) { Start-Sleep -Milliseconds 200 } };"
                    + "if (-not $w) { Write-Output 'timeout'; exit };"
                    + "$h = $w.MainWindowHandle.ToInt64();"
                    + "for ($i = 0; $i -lt 5; $i++) {"
                    + " [PultWin]::Focus($w.MainWindowHandle) | Out-Null;"
                    + " Start-Sleep -Milliseconds 250;"
                    + " if ([PultWin]::GetForegroundWindow().ToInt64() -eq $h) { Write-Output 'focused'; exit } };"
                    + "Write-Output 'failed';";
            run(script);
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Не удалось вывести окно после запуска " + app.appId(), e);
        }
    }
    @Override
    public String close(AppRegistry.App app, boolean force, long timeout, TimeUnit unit) {
        String process = processNameOf(app);
        if (process == null) {
            return "not_running";
        }
        try {
            long seconds = Math.max(1, unit.toSeconds(timeout));
            String script = "$procs = Get-Process -Name '" + process + "' -ErrorAction SilentlyContinue;"
                    + "if (-not $procs) { Write-Output 'not_running'; exit }"
                    + (force
                    ? "$procs | Stop-Process -Force; Write-Output 'closed'"
                    : "$procs | Where-Object { $_.MainWindowHandle -ne 0 } | ForEach-Object { $_.CloseMainWindow() | Out-Null };"
                    + "$deadline = (Get-Date).AddSeconds(" + seconds + ");"
                    + "while ((Get-Date) -lt $deadline) {"
                    + " if (-not (Get-Process -Name '" + process + "' -ErrorAction SilentlyContinue)) { Write-Output 'closed'; exit };"
                    + " Start-Sleep -Milliseconds 250 };"
                    + "Write-Output 'close_requested'");
            String state = run(script).trim();
            return state.isEmpty() ? "not_running" : state;
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Не удалось закрыть программу " + app.appId(), e);
            return "not_running";
        }
    }

    /**
     * Актуальное главное окно программы по её процессу (JNA). Программы могут пересоздавать
     * окно, поэтому дескриптор берётся заново при каждом обращении.
     */
    public com.sun.jna.platform.win32.WinDef.HWND windowHandle(AppRegistry.App app) {
        String process = processNameOf(app);
        if (process == null) {
            return null;
        }
        return ru.pult.pc.scripts.WindowTarget.find(process, null)
                .map(ru.pult.pc.scripts.WindowTarget.Found::handle)
                .orElse(null);
    }
    /**
     * Имя процесса для поиска окна. Пусто, если определить нельзя.
     * Для store берётся из известного AUMID; для остальных — из exePath.
     */
    static String processNameOf(AppRegistry.App app) {
        if ("store".equals(app.source())) {
            return storeProcessOf(app.key());
        }
        if (app.exePath() == null) {
            return null;
        }
        String fileName = Path.of(app.exePath()).getFileName().toString();
        if (fileName.toLowerCase(Locale.ROOT).endsWith(".exe")) {
            fileName = fileName.substring(0, fileName.length() - 4);
        }
        return safe(fileName);
    }

    /** Процесс по AUMID вида Пакет_издатель!App. Пусто, если пакет неизвестен. */
    static String storeProcessOf(String aumid) {
        if (aumid == null) {
            return null;
        }
        String pkg = aumid.contains("!") ? aumid.substring(0, aumid.indexOf('!')) : aumid;
        int underscore = pkg.indexOf('_');
        String base = underscore > 0 ? pkg.substring(0, underscore) : pkg;
        String process = KNOWN_STORE_PROCESSES.get(base);
        return process == null ? null : safe(process);
    }

    /** Защита от вставки в скрипт: только безопасные символы имени процесса. */
    private static String safe(String name) {
        // Допускаются буквы, цифры, пробел и . _ - + (встречается в именах вроде notepad++).
        // Кавычки, ; и прочие спецсимволы исключены: они могли бы выйти из строки PowerShell.
        return name.matches("[A-Za-z0-9 ._+\\-]+") ? name : null;
    }

    private static String addType() {
        return "Add-Type -TypeDefinition @'\n" + USER32 + "\n'@ -ErrorAction SilentlyContinue;";
    }

    /**
     * Запуск скрипта через -EncodedCommand (base64 UTF-16LE). Скрипт с C#-кодом (Add-Type)
     * через -Command ломается: кавычки и переводы строк обрезаются командной строкой Windows.
     */
    /** Последняя непустая строка вывода: служебные строки PowerShell остаются выше. */
    static String lastLine(String output) {
        String[] lines = output.trim().split("\\R");
        return lines.length == 0 ? "" : lines[lines.length - 1].trim();
    }

    private static String run(String script) throws IOException, InterruptedException {
        // Отключаем служебный прогресс PowerShell: иначе в stdout попадает XML (#< CLIXML) и сравнение ответа ломается.
        String prepared = "$ProgressPreference = 'SilentlyContinue';" + script;
        String encoded = Base64.getEncoder().encodeToString(prepared.getBytes(StandardCharsets.UTF_16LE));
        Process process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded)
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!process.waitFor(20, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("Таймаут PowerShell");
        }
        return output;
    }
}
