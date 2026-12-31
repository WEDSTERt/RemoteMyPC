package ru.pult.pc.launchers;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Сборщик Ubisoft Connect (docs/protocol.md, раздел 9.1, 9.4 и 9.4a).
 * ID игры — имя подраздела реестра (число). Значение InstallDir записано с прямыми слешами,
 * поэтому путь нормализуется. Название в реестре не хранится: берётся из имени каталога.
 *
 * Чтение реестра выполняется через reg query (без JNA), разбор — отдельным методом для тестов.
 */
public final class UbisoftScanner {

    /** Установленная игра Ubisoft. */
    public record Game(String id, String name, Path installDir) {
        public Game {
            if (id == null || !id.matches("\\d+")) {
                throw new IllegalArgumentException("ID Ubisoft должен быть числом");
            }
        }
    }

    static final String INSTALLS_KEY = "HKLM\\SOFTWARE\\WOW6432Node\\Ubisoft\\Launcher\\Installs";

    /** Все игры из реестра. Пусто, если ключа нет. */
    public List<Game> scan() {
        List<Game> games = new ArrayList<>();
        for (String line : RegistryReader.subkeys(INSTALLS_KEY)) {
            String id = line.substring(line.lastIndexOf('\\') + 1);
            String installDir = RegistryReader.value(INSTALLS_KEY + "\\" + id, "InstallDir").orElse(null);
            toGame(id, installDir).ifPresent(games::add);
        }
        return games;
    }

    /** Преобразование записи. Чистая функция, тестируется на фикстурах. */
    static Optional<Game> toGame(String id, String installDir) {
        if (id == null || !id.matches("\\d+") || installDir == null || installDir.isBlank()) {
            return Optional.empty();
        }
        Path dir = Path.of(normalize(installDir));
        String name = dir.getFileName() == null ? id : dir.getFileName().toString();
        return Optional.of(new Game(id, name, dir));
    }

    /** Прямые слеши Windows-пути в обратные: C:/x/y -> C:\x\y. */
    static String normalize(String path) {
        return path.replace('/', '\\').replaceAll("\\\\+$", "");
    }

    /** Запуск игры: uplay://launch/<ID>/0 (раздел 9.2). */
    public static String launchUri(Game game) {
        return "uplay://launch/" + game.id() + "/0";
    }
}
