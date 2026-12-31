package ru.pult.pc.launchers;

import ru.pult.pc.storage.AppRegistry;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Построение команды запуска (docs/protocol.md, раздел 4.5).
 * Обычные программы — через explorer.exe, чтобы процесс не наследовал права клиента.
 * Программы с runAsAdmin (или requireAdministrator по манифесту) — напрямую.
 * Здесь только строится команда; сам запуск выполняет вызывающий код.
 */
public final class AppLauncher {

    /** Команда запуска: исполняемый файл и аргументы. */
    public record Command(List<String> argv) {
        public Command {
            argv = List.copyOf(argv);
        }
    }

    /** Строит команду запуска для записи реестра. Пусто, если способ запуска не определён. */
    /** Клиент запущен с правами администратора (определяется один раз: net session возвращает 0 только у администратора). */
    static final boolean ELEVATED = isElevated();

    static boolean isElevated() {
        try {
            Process p = new ProcessBuilder("net", "session").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }
    public Command commandFor(AppRegistry.App app) {
        Objects.requireNonNull(app, "app");
        if (app.source().equals("store")) {
            // AUMID запускается через explorer (shell:AppsFolder), повышенные права не нужны.
            return new Command(List.of("explorer.exe", "shell:AppsFolder\\" + app.key()));
        }
        // Игра из Steam/Epic/Ubisoft с выбранным exe и клиентом с правами администратора: прямой запуск без UAC (версия 1.16).
        boolean launcherGame = app.source().equals("steam") || app.source().equals("epic") || app.source().equals("ubisoft");
        if (launcherGame && app.exePath() != null && ELEVATED) {
            return new Command(directArgv(app));
        }
        // Клиент с правами администратора: лаунчер запускает игру сам, игра наследует права без UAC (версия 1.16).
        // Работает, если лаунчер не запущен без прав: иначе запрос пойдёт уже запущенной копии.
        if (ELEVATED && app.source().equals("steam")) {
            Optional<String> steam = RegistryReader.value("HKCU\\Software\\Valve\\Steam", "SteamExe");
            if (steam.isPresent()) {
                return new Command(List.of(steam.get(), "-applaunch", app.key()));
            }
        }
        if (ELEVATED && app.source().equals("ubisoft")) {
            Optional<String> ubisoft = ubisoftLauncher();
            if (ubisoft.isPresent()) {
                return new Command(List.of(ubisoft.get(), "uplay://launch/" + app.key() + "/0"));
            }
        }        if (app.source().equals("steam")) {
            return new Command(List.of("explorer.exe", "steam://rungameid/" + app.key()));
        }
        if (app.source().equals("epic")) {
            return new Command(List.of("explorer.exe",
                    "com.epicgames.launcher://apps/" + app.key() + "?action=launch"));
        }
        if (app.source().equals("ubisoft")) {
            return new Command(List.of("explorer.exe", "uplay://launch/" + app.key() + "/0"));
        }
        if (app.exePath() == null) {
            return null;
        }
        // Клиент с правами администратора: программы стартуют напрямую и наследуют права без запроса UAC (версия 1.16).
        if (app.runAsAdmin() || ELEVATED) {
            return new Command(directArgv(app));
        }
        return new Command(List.of("explorer.exe", app.exePath()));
    }

    /** Путь к UbisoftGameLauncher.exe из реестра или стандартный путь установки. */
    static Optional<String> ubisoftLauncher() {
        Optional<String> dir = RegistryReader.value("HKLM\\SOFTWARE\\WOW6432Node\\Ubisoft\\Launcher", "InstallDir");
        String base = dir.orElse("C:\\Program Files (x86)\\Ubisoft\\Ubisoft Game Launcher\\");
        java.nio.file.Path exe = java.nio.file.Path.of(base, "UbisoftGameLauncher.exe");
        return java.nio.file.Files.exists(exe) ? Optional.of(exe.toString()) : Optional.empty();
    }
    /** Запуск напрямую (для runAsAdmin): exe и, при наличии, аргументы ярлыка. */
    private static List<String> directArgv(AppRegistry.App app) {
        List<String> argv = new ArrayList<>();
        argv.add(app.exePath());
        if (app.launchArg() != null && !app.launchArg().isBlank()) {
            argv.add(app.launchArg());
        }
        return argv;
    }

    /** Запуск команды. Возвращает процесс; исключение — при невозможности запустить. */
    public Process start(Command command) throws IOException {
        return new ProcessBuilder(command.argv()).start();
    }
}
