package ru.pult.pc.launchers;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Сборщик GOG Galaxy (docs/protocol.md, раздел 9.1 и 9.4).
 *
 * ВНИМАНИЕ: не проверен на реальных данных. На машине разработчика записей GOG нет,
 * поэтому разбор реализован по описанию протокола. Перед выпуском нужна проверка
 * на установленной игре GOG (см. раздел 12 протокола).
 *
 * Ключ: HKLM\SOFTWARE\WOW6432Node\GOG.com\Games\<gameID>, поля gameName, exe, path.
 * exe может быть абсолютным путём или относительным к path (раздел 9.4).
 */
public final class GogScanner {

    static final String GAMES_KEY = "HKLM\\SOFTWARE\\WOW6432Node\\GOG.com\\Games";

    /** Игра GOG. */
    public record Game(String gameId, String name, Path exePath) {
        public Game {
            if (gameId == null || gameId.isBlank()) {
                throw new IllegalArgumentException("gameID обязателен");
            }
        }
    }

    /** Все игры из реестра. Пусто, если ключа нет (на машине разработчика так и есть). */
    public List<Game> scan() {
        List<Game> games = new ArrayList<>();
        for (String line : RegistryReader.subkeys(GAMES_KEY)) {
            String id = line.substring(line.lastIndexOf('\\') + 1);
            String name = RegistryReader.value(GAMES_KEY + "\\" + id, "gameName").orElse(null);
            String exe = RegistryReader.value(GAMES_KEY + "\\" + id, "exe").orElse(null);
            String path = RegistryReader.value(GAMES_KEY + "\\" + id, "path").orElse(null);
            toGame(id, name, exe, path).ifPresent(games::add);
        }
        return games;
    }

    /** Преобразование записи. Чистая функция, тестируется на фикстурах. */
    static Optional<Game> toGame(String id, String name, String exe, String path) {
        if (id == null || id.isBlank() || name == null || name.isBlank() || exe == null || exe.isBlank()) {
            return Optional.empty();
        }
        Path exePath = Path.of(exe);
        if (!exePath.isAbsolute() && path != null && !path.isBlank()) {
            exePath = Path.of(path).resolve(exe);
        }
        return Optional.of(new Game(id, name, exePath));
    }
}
