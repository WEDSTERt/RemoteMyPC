package ru.pult.pc.launchers;

import ru.pult.pc.storage.AppRegistry;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Программы в трее (оверлей, docs/protocol.md, раздел 4.13).
 * Список значков — из HKCU\Control Panel\NotifyIconSettings. В результат попадают только программы,
 * чей процесс сейчас запущен: значки удалённых или выключенных программ отбрасываются.
 */
public final class TrayIcons {

    static final String SETTINGS_KEY = "HKCU\\Control Panel\\NotifyIconSettings";

    /** Программа в трее. */
    public record TrayProgram(String process, String name, String exePath, String tooltip) {
    }

    private TrayIcons() {
    }

    /**
     * Значки трея, у которых процесс запущен. Весь раздел читается одним вызовом reg query /s,
     * а не по значку: раньше на каждый значок запускался отдельный reg.exe (около 190 процессов,
     * 10 секунд), и телефон не успевал получить ответ.
     */
    public static List<TrayProgram> running() {
        Set<String> runningProcesses = runningProcessNames();
        List<TrayProgram> result = new ArrayList<>();
        for (Map<String, String> entry : RegistryReader.readTree(SETTINGS_KEY)) {
            Optional<TrayProgram> program = toProgram(entry.get("ExecutablePath"),
                    entry.get("InitialTooltip"), runningProcesses);
            program.ifPresent(result::add);
        }
        return result;
    }
    /** Папки Windows, соответствующие GUID-префиксам путей трея (протокол 4.13, версия 1.9). */
    static final java.util.Map<String, String> KNOWN_FOLDER_GUIDS = java.util.Map.of(
            "{6D809377-6AF0-444B-8957-A3773F02200E}", System.getenv().getOrDefault("ProgramFiles", "C:\\Program Files"),
            "{7C5A40EF-A0FB-4BFC-874A-C0F2E0B9FA8E}", System.getenv().getOrDefault("ProgramFiles(x86)", "C:\\Program Files (x86)"),
            "{1AC14E77-02E7-4E5D-B744-2EB1AE5198B7}", "C:\\Windows\\System32",
            "{F38BF404-1D43-42F2-9305-67DE0B28FC23}", "C:\\Windows");

    /**
     * Полный путь к exe: GUID-префикс заменяется папкой Windows. Пусто, если путь нельзя
     * определить или файла нет.
     */
    static Optional<String> resolveExePath(String exePath) {
        if (exePath == null || exePath.isBlank()) {
            return Optional.empty();
        }
        String resolved = exePath;
        if (exePath.startsWith("{")) {
            int close = exePath.indexOf('}');
            if (close < 0) {
                return Optional.empty();
            }
            String folder = KNOWN_FOLDER_GUIDS.get(exePath.substring(0, close + 1).toUpperCase(Locale.ROOT));
            if (folder == null) {
                return Optional.empty();
            }
            resolved = folder + exePath.substring(close + 1);
        }
        return java.nio.file.Files.exists(Path.of(resolved)) ? Optional.of(resolved) : Optional.empty();
    }
    /** Разбор одного значка. Чистая функция, тестируется на фикстурах. */
    /** Служебные значки, которые не являются программами пользователя. */
    static final Set<String> SYSTEM = Set.of("explorer", "java", "javaw", "sihost", "securityhealthsystray", "shellexperiencehost");

    static Optional<TrayProgram> toProgram(String exePath, String tooltip, Set<String> runningProcesses) {
        if (exePath == null || exePath.isBlank()) {
            return Optional.empty();
        }
        String process = processOf(exePath);
        String key = process.toLowerCase(Locale.ROOT);
        if (process.isEmpty() || !runningProcesses.contains(key) || SYSTEM.contains(key)) {
            return Optional.empty();
        }
        Optional<String> resolved = resolveExePath(exePath);
        if (resolved.isEmpty()) {
            return Optional.empty();
        }
        String name = tooltip == null || tooltip.isBlank() ? process : tooltip;
        return Optional.of(new TrayProgram(process, name, resolved.get(), tooltip));
    }

    /** Имя процесса из пути: без каталога и без .exe. */
    static String processOf(String exePath) {
        String file = exePath.substring(Math.max(exePath.lastIndexOf('\\'), exePath.lastIndexOf('/')) + 1);
        return file.toLowerCase(Locale.ROOT).endsWith(".exe") ? file.substring(0, file.length() - 4) : file;
    }

    /** Имена всех запущенных процессов (нижний регистр, без .exe). Через tasklist. */
    static Set<String> runningProcessNames() {
        java.util.HashSet<String> names = new java.util.HashSet<>();
        try {
            Process p = new ProcessBuilder("tasklist", "/FO", "CSV", "/NH").redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.Charset.defaultCharset());
            p.waitFor(10, TimeUnit.SECONDS);
            for (String line : out.split("\\R")) {
                String[] cols = line.split("\",\"");
                if (cols.length > 0) {
                    String name = cols[0].replace("\"", "").trim();
                    if (name.toLowerCase(Locale.ROOT).endsWith(".exe")) {
                        name = name.substring(0, name.length() - 4);
                    }
                    names.add(name.toLowerCase(Locale.ROOT));
                }
            }
        } catch (Exception e) {
            return Set.of();
        }
        return names;
    }
}
