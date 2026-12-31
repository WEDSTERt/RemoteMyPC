package ru.pult.pc.launchers;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Разбор манифестов лаунчеров на фикстурах (раздел 9.4a: форматы сняты с реальных установок). */
class LauncherManifestsTest {

    @TempDir
    Path dir;

    private final ObjectMapper mapper = new ObjectMapper();

    // ---- Steam ----

    @Test
    void steamManifestParsedWithUtf8Name() throws Exception {
        String acf = """
                "AppState"
                {
                \t"appid"\t\t"1468810"
                \t"name"\t\t"鬼谷八荒 Tale of Immortal"
                \t"installdir"\t\t"鬼谷八荒"
                }
                """;
        Path lib = dir.resolve("lib");
        Path common = lib.resolve("steamapps").resolve("common").resolve("鬼谷八荒");
        Files.createDirectories(common);
        Path manifest = lib.resolve("steamapps").resolve("appmanifest_1468810.acf");
        Files.createDirectories(manifest.getParent());
        Files.writeString(manifest, acf, java.nio.charset.StandardCharsets.UTF_8);

        var game = new SteamScanner(dir).parseManifest(manifest, lib);
        assertTrue(game.isPresent());
        assertEquals(1468810L, game.get().appId());
        assertEquals("鬼谷八荒 Tale of Immortal", game.get().name());
        assertEquals(common, game.get().installDir());
    }

    @Test
    void steamManifestWithoutInstalldirIsSkipped() throws Exception {
        Path lib = dir.resolve("lib");
        Files.createDirectories(lib.resolve("steamapps"));
        Path manifest = lib.resolve("steamapps").resolve("appmanifest_1.acf");
        Files.writeString(manifest, "\"AppState\"\n{\n\t\"appid\"\t\t\"1\"\n\t\"name\"\t\t\"X\"\n}\n");
        assertTrue(new SteamScanner(dir).parseManifest(manifest, lib).isEmpty());
    }

    @Test
    void steamLibrariesReadFromVdfWithRedactedValues() throws Exception {
        Path steam = dir.resolve("Steam");
        Files.createDirectories(steam.resolve("steamapps"));
        String vdf = """
                "libraryfolders"
                {
                \t"0"
                \t{
                \t\t"path"\t\t"D:\\\\SteamLibrary"
                \t\t"apps"
                \t\t{
                \t\t\t"228980"\t\t"[REDACTED]"
                \t\t\t"570"\t\t"83633098754"
                \t\t}
                \t}
                }
                """;
        Files.writeString(steam.resolve("steamapps").resolve("libraryfolders.vdf"), vdf);
        List<Path> libs = new SteamScanner(steam).libraries();
        assertEquals(List.of(Path.of("D:\\SteamLibrary")), libs);
    }

    @Test
    void steamExeFilterDropsServiceFiles() throws Exception {
        Path game = dir.resolve("game");
        Files.createDirectories(game.resolve("MelonLoader"));
        Files.createDirectories(game.resolve("_CommonRedist"));
        Files.createFile(game.resolve("main.exe"));
        Files.createFile(game.resolve("UnityCrashHandler64.exe"));
        Files.createFile(game.resolve("MelonLoader").resolve("Cpp2IL.exe"));
        Files.createFile(game.resolve("_CommonRedist").resolve("vc_redist.x64.exe"));
        List<Path> candidates = SteamScanner.findExeCandidates(game);
        assertEquals(List.of(game.resolve("main.exe")), candidates, "служебные exe исключены");
    }

    @Test
    void steamSingleCandidateIsChosenAutomatically() throws Exception {
        Path game = dir.resolve("g");
        Files.createDirectories(game);
        Path exe = Files.createFile(game.resolve("game.exe"));
        var g = new SteamScanner.Game(1L, "G", game, List.of(exe));
        assertEquals(Optional.of(exe), g.singleExe());
    }

    @Test
    void steamSeveralCandidatesNeedUserChoice() throws Exception {
        Path game = dir.resolve("g2");
        Files.createDirectories(game);
        Path a = Files.createFile(game.resolve("a.exe"));
        Path b = Files.createFile(game.resolve("b.exe"));
        var g = new SteamScanner.Game(2L, "G2", game, List.of(a, b));
        assertTrue(g.singleExe().isEmpty());
    }

    // ---- Epic ----

    @Test
    void epicGameIsParsed() throws Exception {
        var node = mapper.readTree("""
                {"DisplayName":"UNBEATABLE","AppName":"1e55ae3b9f4544c1a3bbc4f4c4b1d219",
                 "InstallLocation":"C:\\\\Program Files\\\\Epic Games\\\\UnbeatablejDJPO",
                 "LaunchExecutable":"UNBEATABLE.exe"}
                """);
        var game = new EpicScanner(dir, mapper).toGame(node);
        assertTrue(game.isPresent());
        assertEquals("1e55ae3b9f4544c1a3bbc4f4c4b1d219", game.get().appName());
        assertEquals("UNBEATABLE", game.get().displayName());
        assertEquals(Path.of("C:\\Program Files\\Epic Games\\UnbeatablejDJPO", "UNBEATABLE.exe"),
                game.get().exePath());
    }

    @Test
    void epicPluginsAndEngineAreNotGames() throws Exception {
        for (String json : List.of(
                "{\"DisplayName\":\"Fab UE Plugin\",\"AppName\":\"FabPlugin_5.6\",\"InstallLocation\":\"C:\\\\x\",\"LaunchExecutable\":\"\"}",
                "{\"DisplayName\":\"Quixel Bridge\",\"AppName\":\"QuixelBridge_5.5\",\"InstallLocation\":\"C:\\\\x\",\"LaunchExecutable\":\"\"}",
                "{\"DisplayName\":\"Unreal Engine\",\"AppName\":\"UE_5.8\",\"InstallLocation\":\"C:\\\\x\",\"LaunchExecutable\":\"Engine/Binaries/Win64/UnrealEditor.exe\"}")) {
            assertTrue(new EpicScanner(dir, mapper).toGame(mapper.readTree(json)).isEmpty(), json);
        }
    }

    @Test
    void epicGameWithEmptyExecutableIsKept() throws Exception {
        // Пустой exe не означает «не игра»: запуск идёт по AppName.
        var node = mapper.readTree("{\"DisplayName\":\"Игра\",\"AppName\":\"Game123\",\"InstallLocation\":\"C:\\\\g\",\"LaunchExecutable\":\"\"}");
        assertTrue(new EpicScanner(dir, mapper).toGame(node).isPresent());
    }

    @Test
    void epicMissingAppNameIsSkipped() throws Exception {
        var node = mapper.readTree("{\"DisplayName\":\"X\",\"InstallLocation\":\"C:\\\\x\",\"LaunchExecutable\":\"x.exe\"}");
        assertTrue(new EpicScanner(dir, mapper).toGame(node).isEmpty());
    }

    @Test
    void epicLaunchUriUsesAppName() {
        var game = new EpicScanner.Game("Sugar", "Sugar", null, null);
        assertEquals("com.epicgames.launcher://apps/Sugar?action=launch", EpicScanner.launchUri(game));
    }

    // ---- Ubisoft ----

    @Test
    void ubisoftIdFromSubkeyAndPathNormalized() {
        var game = UbisoftScanner.toGame("1842",
                "C:/Program Files (x86)/Ubisoft/Ubisoft Game Launcher/games/Tom Clancy's Rainbow Six Siege RUS/");
        assertTrue(game.isPresent());
        assertEquals("1842", game.get().id());
        assertEquals("Tom Clancy's Rainbow Six Siege RUS", game.get().name());
        assertFalse(game.get().installDir().toString().contains("/"), "слеши нормализованы");
    }

    @Test
    void ubisoftNonNumericIdRejected() {
        assertTrue(UbisoftScanner.toGame("abc", "C:/x").isEmpty());
    }

    @Test
    void ubisoftLaunchUri() {
        var game = new UbisoftScanner.Game("1842", "R6", Path.of("C:\\x"));
        assertEquals("uplay://launch/1842/0", UbisoftScanner.launchUri(game));
    }

    // ---- GOG (по протоколу, не проверен на реальных данных) ----

    @Test
    void gogAbsoluteExeUsedAsIs() {
        var game = GogScanner.toGame("1207658", "Игра", "C:\\GOG Games\\Игра\\game.exe", "C:\\GOG Games\\Игра");
        assertTrue(game.isPresent());
        assertEquals(Path.of("C:\\GOG Games\\Игра\\game.exe"), game.get().exePath());
    }

    @Test
    void gogRelativeExeResolvedAgainstPath() {
        var game = GogScanner.toGame("1", "G", "game.exe", "C:\\GOG Games\\G");
        assertEquals(Path.of("C:\\GOG Games\\G", "game.exe"), game.get().exePath());
    }

    @Test
    void gogWithoutExeSkipped() {
        assertTrue(GogScanner.toGame("1", "G", null, "C:\\x").isEmpty());
    }
}
