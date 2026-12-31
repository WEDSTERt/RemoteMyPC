package ru.pult.pc.launchers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Сборщик Steam (docs/protocol.md, раздел 9.1 и 9.3 и 9.4a).
 * Библиотеки берутся из libraryfolders.vdf, игры — из appmanifest_<appid>.acf.
 * Exe в манифесте нет: основной exe ищется в каталоге игры с исключением служебных файлов.
 */
public final class SteamScanner {

    /** Служебные exe, которые никогда не считаются основным файлом игры (раздел 9.4a). */
    static final List<String> SERVICE_EXE_MARKERS = List.of(
            "unitycrashhandler", "ue4prereqsetup", "vc_redist", "dxsetup", "dotnet",
            "crashreport", "unitycrash", "installer", "setup", "uninstall", "launcher_helper");

    /** Служебные каталоги, в которых exe не ищется (раздел 9.3). */
    static final List<String> SERVICE_DIRS = List.of(
            "_commonredist", "redist", "engine\\binaries", "melonloader", "bepinex",
            "xunity auto translator", "dotnet", "directx", "vcredist");

    /** Игра Steam: appid, название, каталог, список exe-кандидатов. */
    public record Game(long appId, String name, Path installDir, List<Path> exeCandidates) {
        public Game {
            exeCandidates = List.copyOf(exeCandidates);
        }

        /** Основной exe: если кандидат один — он, если несколько — null (выбор пользователя). */
        public Optional<Path> singleExe() {
            return exeCandidates.size() == 1 ? Optional.of(exeCandidates.get(0)) : Optional.empty();
        }
    }

    private static final Pattern KV = Pattern.compile("^\\s*\"([^\"]+)\"\\s+\"([^\"]*)\"\\s*$");

    private final Path steamRoot;

    public SteamScanner(Path steamRoot) {
        this.steamRoot = steamRoot;
    }

    /** Все библиотеки Steam из libraryfolders.vdf. Пусто, если файла нет. */
    public List<Path> libraries() throws IOException {
        Path vdf = steamRoot.resolve("steamapps").resolve("libraryfolders.vdf");
        if (!Files.exists(vdf)) {
            return List.of();
        }
        List<Path> result = new ArrayList<>();
        for (String line : Files.readAllLines(vdf, StandardCharsets.UTF_8)) {
            Matcher m = KV.matcher(line);
            if (m.matches() && m.group(1).equalsIgnoreCase("path")) {
                result.add(Path.of(m.group(2).replace("\\\\", "\\")));
            }
        }
        return result;
    }

    /** Все установленные игры из всех библиотек. Битые манифесты пропускаются. */
    public List<Game> scan() throws IOException {
        List<Game> games = new ArrayList<>();
        for (Path library : libraries()) {
            Path steamapps = library.resolve("steamapps");
            if (!Files.isDirectory(steamapps)) {
                continue;
            }
            try (Stream<Path> files = Files.list(steamapps)) {
                for (Path acf : files.filter(p -> p.getFileName().toString().matches("appmanifest_\\d+\\.acf")).toList()) {
                    parseManifest(acf, library).ifPresent(games::add);
                }
            }
        }
        return games;
    }

    /** Разбор одного appmanifest_<appid>.acf. Пусто, если обязательных полей нет. */
    Optional<Game> parseManifest(Path acf, Path library) {
        try {
            Map<String, String> fields = parseFlat(Files.readString(acf, StandardCharsets.UTF_8));
            String appid = fields.get("appid");
            String name = fields.get("name");
            String installdir = fields.get("installdir");
            if (appid == null || name == null || installdir == null || installdir.isBlank()) {
                return Optional.empty();
            }
            Path dir = library.resolve("steamapps").resolve("common").resolve(installdir);
            List<Path> candidates = findExeCandidates(dir);
            return Optional.of(new Game(Long.parseLong(appid), name, dir, candidates));
        } catch (IOException | NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** Плоский разбор ACF/VDF: только пары "ключ" "значение" верхнего уровня. */
    static Map<String, String> parseFlat(String text) {
        java.util.HashMap<String, String> map = new java.util.HashMap<>();
        for (String line : text.split("\\R")) {
            Matcher m = KV.matcher(line);
            if (m.matches()) {
                map.putIfAbsent(m.group(1), m.group(2));
            }
        }
        return map;
    }

    /** Exe в каталоге игры без служебных файлов и служебных каталогов. */
    static List<Path> findExeCandidates(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(dir, 4)) {
            return files
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".exe"))
                    .filter(p -> !isServiceExe(p, dir))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    static boolean isServiceExe(Path exe, Path gameDir) {
        String name = exe.getFileName().toString().toLowerCase(Locale.ROOT);
        for (String marker : SERVICE_EXE_MARKERS) {
            if (name.contains(marker)) {
                return true;
            }
        }
        String relative = gameDir.relativize(exe).toString().toLowerCase(Locale.ROOT);
        for (String dir : SERVICE_DIRS) {
            if (relative.contains(dir)) {
                return true;
            }
        }
        return false;
    }
}
