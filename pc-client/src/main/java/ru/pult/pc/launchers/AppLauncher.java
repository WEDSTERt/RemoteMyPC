package ru.pult.pc.launchers;

import ru.pult.pc.storage.AppRegistry;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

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
    public Command commandFor(AppRegistry.App app) {
        Objects.requireNonNull(app, "app");
        if (app.source().equals("store")) {
            // AUMID запускается через explorer (shell:AppsFolder), повышенные права не нужны.
            return new Command(List.of("explorer.exe", "shell:AppsFolder\\" + app.key()));
        }
        if (app.source().equals("steam")) {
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
        if (app.runAsAdmin()) {
            return new Command(directArgv(app));
        }
        return new Command(List.of("explorer.exe", app.exePath()));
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
