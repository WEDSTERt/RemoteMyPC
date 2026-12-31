package ru.pult.pc.launchers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Сборщик Epic Games (docs/protocol.md, раздел 9.1, 9.4 и 9.4a).
 * Читает *.item из каталога Manifests. Плагины и движок Unreal отфильтровываются:
 * они не являются играми и попали бы в список без фильтра.
 */
public final class EpicScanner {

    /** Игра Epic: AppName (для URI запуска), название, exe (может быть null). */
    public record Game(String appName, String displayName, Path installLocation, Path exePath) {
        public Game {
            if (appName == null || appName.isBlank()) {
                throw new IllegalArgumentException("AppName обязателен");
            }
        }
    }

    private final Path manifestsDir;
    private final ObjectMapper mapper;

    public EpicScanner(Path manifestsDir, ObjectMapper mapper) {
        this.manifestsDir = manifestsDir;
        this.mapper = mapper;
    }

    /** URI запуска игры Epic (раздел 9.2): по AppName. */
    public static String launchUri(Game game) {
        return "com.epicgames.launcher://apps/" + game.appName() + "?action=launch";
    }
    /** Каталог манифестов по умолчанию. */
    public static Path defaultManifestsDir() {
        String programData = System.getenv().getOrDefault("ProgramData", "C:\\ProgramData");
        return Path.of(programData, "Epic", "EpicGamesLauncher", "Data", "Manifests");
    }

    /** Все игры Epic. Плагины и движок отфильтрованы, битые файлы пропущены. */
    public List<Game> scan() throws IOException {
        if (!Files.isDirectory(manifestsDir)) {
            return List.of();
        }
        List<Game> games = new ArrayList<>();
        try (Stream<Path> files = Files.list(manifestsDir)) {
            for (Path item : files.filter(p -> p.getFileName().toString().endsWith(".item")).toList()) {
                parseItem(item).ifPresent(games::add);
            }
        }
        return games;
    }

    /** Разбор одного .item. Пусто, если это не игра или файл повреждён. */
    Optional<Game> parseItem(Path item) {
        try {
            JsonNode node = mapper.readTree(Files.readString(item, StandardCharsets.UTF_8));
            return toGame(node);
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Преобразование JSON в игру. Чистая функция, тестируется на фикстурах. */
    Optional<Game> toGame(JsonNode node) {
        String appName = text(node, "AppName");
        String displayName = text(node, "DisplayName");
        String location = text(node, "InstallLocation");
        String executable = text(node, "LaunchExecutable");
        if (appName == null || displayName == null) {
            return Optional.empty();
        }
        if (isNotGame(appName, executable)) {
            return Optional.empty();
        }
        Path exe = null;
        if (executable != null && location != null) {
            Path candidate = Path.of(location).resolve(executable);
            exe = candidate;
        }
        return Optional.of(new Game(appName, displayName,
                location == null ? null : Path.of(location), exe));
    }

    /**
     * Признаки записи, которая не является игрой (раздел 9.4a): плагины и Quixel,
     * версии движка UE_, либо exe внутри Engine/. Пустой exe сам по себе признаком не является.
     */
    static boolean isNotGame(String appName, String executable) {
        if (appName.contains("Plugin") || appName.contains("Quixel")) {
            return true;
        }
        if (appName.startsWith("UE_")) {
            return true;
        }
        // Пустой exe не означает «не игра»: такая игра запускается по AppName (раздел 9.2).
        return executable != null && executable.startsWith("Engine/");
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || !v.isTextual()) {
            return null;
        }
        String s = v.asText();
        return s.isBlank() ? null : s;
    }
}
