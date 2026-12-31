package ru.pult.pc.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Сопоставление программ при сканировании (docs/protocol.md, раздел 9.6). */
class AppRegistryTest {

    @TempDir
    Path dir;

    private final ObjectMapper mapper = new ObjectMapper();

    private AppRegistry registry() throws Exception {
        return new AppRegistry(dir.resolve("apps.json"), mapper);
    }

    private static AppRegistry.Found startmenu(String exe, String name) {
        return new AppRegistry.Found("startmenu", exe, name, exe, null);
    }

    private static AppRegistry.Found store(String aumid, String name) {
        return new AppRegistry.Found("store", aumid, name, null, null);
    }

    @Test
    void newProgramGetsAppId() throws Exception {
        AppRegistry r = registry();
        r.sync(List.of(startmenu("C:\\Windows\\notepad.exe", "Блокнот")));
        AppRegistry.App app = r.visible(false).get(0);
        assertTrue(app.appId().startsWith("startmenu-"));
        assertEquals("Блокнот", app.name());
    }

    @Test
    void appIdIsStableAcrossRescans() throws Exception {
        AppRegistry r = registry();
        r.sync(List.of(startmenu("C:\\Windows\\notepad.exe", "Блокнот")));
        String first = r.visible(false).get(0).appId();
        r.sync(List.of(startmenu("C:\\Windows\\notepad.exe", "Блокнот")));
        r.sync(List.of(startmenu("C:\\Windows\\notepad.exe", "Блокнот")));
        assertEquals(first, r.visible(false).get(0).appId(), "appId не пересчитывается");
    }

    @Test
    void appIdSurvivesRestart() throws Exception {
        AppRegistry r = registry();
        r.sync(List.of(startmenu("C:\\Windows\\notepad.exe", "Блокнот")));
        String first = r.visible(false).get(0).appId();
        AppRegistry reloaded = registry();
        reloaded.sync(List.of(startmenu("C:\\Windows\\notepad.exe", "Блокнот")));
        assertEquals(first, reloaded.visible(false).get(0).appId());
    }

    @Test
    void matchedByExePathWhenShortcutNameChanged() throws Exception {
        AppRegistry r = registry();
        r.sync(List.of(startmenu("C:\\Games\\game.exe", "Игра")));
        String first = r.visible(false).get(0).appId();
        // Ярлык переименован, но путь к exe тот же — запись должна сохранить appId.
        r.sync(List.of(new AppRegistry.Found("startmenu", "C:\\Games\\game.exe", "Игра (новое имя)",
                "C:\\Games\\game.exe", null)));
        assertEquals(first, r.visible(false).get(0).appId());
    }

    @Test
    void missingProgramIsMarkedNotDeleted() throws Exception {
        AppRegistry r = registry();
        r.sync(List.of(startmenu("C:\\Tools\\tool.exe", "Инструмент")));
        String appId = r.visible(false).get(0).appId();
        r.sync(List.of());
        assertTrue(r.visible(false).isEmpty(), "пропавшая программа не возвращается в списке");
        AppRegistry.App kept = r.find(appId).orElseThrow();
        assertTrue(kept.missing(), "запись помечена missing");
    }

    @Test
    void missingProgramRestoredKeepsAppId() throws Exception {
        AppRegistry r = registry();
        r.sync(List.of(startmenu("C:\\Tools\\tool.exe", "Инструмент")));
        String appId = r.visible(false).get(0).appId();
        r.sync(List.of());
        r.sync(List.of(startmenu("C:\\Tools\\tool.exe", "Инструмент")));
        AppRegistry.App back = r.find(appId).orElseThrow();
        assertFalse(back.missing());
        assertEquals(appId, back.appId(), "вернувшаяся программа получает прежний appId");
    }

    @Test
    void renameKeepsAppIdAndName() throws Exception {
        AppRegistry r = registry();
        r.sync(List.of(startmenu("C:\\Windows\\calc.exe", "Калькулятор")));
        String appId = r.visible(false).get(0).appId();
        r.rename(appId, "Калькулятор (мой)");
        r.sync(List.of(startmenu("C:\\Windows\\calc.exe", "Калькулятор")));
        AppRegistry.App app = r.find(appId).orElseThrow();
        assertEquals("Калькулятор (мой)", app.name(), "ручное имя не перезаписывается сканированием");
    }

    @Test
    void hiddenFlagKeptOnRescan() throws Exception {
        AppRegistry r = registry();
        r.sync(List.of(startmenu("C:\\Windows\\mspaint.exe", "Paint")));
        String appId = r.visible(false).get(0).appId();
        r.setHidden(appId, true);
        r.sync(List.of(startmenu("C:\\Windows\\mspaint.exe", "Paint")));
        assertTrue(r.find(appId).orElseThrow().hidden(), "скрытие сохраняется при пересканировании");
        assertTrue(r.visible(false).isEmpty(), "скрытая программа не в списке по умолчанию");
        assertEquals(1, r.visible(true).size(), "с includeHidden она возвращается");
    }

    @Test
    void storeAppMatchedByAumid() throws Exception {
        AppRegistry r = registry();
        String aumid = "Microsoft.WindowsCalculator_8wekyb3d8bbwe!App";
        r.sync(List.of(store(aumid, "Калькулятор")));
        String first = r.visible(false).get(0).appId();
        assertTrue(first.startsWith("store-"));
        r.sync(List.of(store(aumid, "Калькулятор")));
        assertEquals(first, r.visible(false).get(0).appId());
    }

    @Test
    void revisionGrowsOnlyOnRealChange() throws Exception {
        AppRegistry r = registry();
        r.sync(List.of(startmenu("C:\\a.exe", "A")));
        long afterFirst = r.revision();
        r.sync(List.of(startmenu("C:\\a.exe", "A")));
        assertEquals(afterFirst, r.revision(), "без изменений ревизия не меняется");
        r.sync(List.of(startmenu("C:\\a.exe", "A"), startmenu("C:\\b.exe", "B")));
        assertTrue(r.revision() > afterFirst, "новая программа увеличивает ревизию");
    }

    @Test
    void duplicateSameKeyDoesNotCreateSecondRecord() throws Exception {
        AppRegistry r = registry();
        r.sync(List.of(startmenu("C:\\x.exe", "X"), startmenu("C:\\x.exe", "X")));
        assertEquals(1, r.all().size());
    }

    @Test
    void registrySurvivesReload() throws Exception {
        AppRegistry r = registry();
        r.sync(List.of(startmenu("C:\\s.exe", "S")));
        AppRegistry reloaded = registry();
        assertEquals(1, reloaded.visible(false).size());
        assertEquals("S", reloaded.visible(false).get(0).name());
    }

    @Test
    void chosenExeOverridesScannedAndSurvivesRescan() throws Exception {
        AppRegistry r = registry();
        r.sync(List.of(new AppRegistry.Found("steam", "292030", "Игра", null, null)));
        String appId = r.visible(false).get(0).appId();
        assertNull(r.visible(false).get(0).exePath());
        r.chooseExe(appId, "D:\\SteamLibrary\\steamapps\\common\\Игра\\main.exe");
        assertEquals("D:\\SteamLibrary\\steamapps\\common\\Игра\\main.exe", r.find(appId).orElseThrow().exePath());
        // Пересканирование с другим кандидатом не сбрасывает выбор.
        r.sync(List.of(new AppRegistry.Found("steam", "292030", "Игра", "D:\\other.exe", null)));
        assertEquals("D:\\SteamLibrary\\steamapps\\common\\Игра\\main.exe", r.find(appId).orElseThrow().exePath());
    }

    @Test
    void chosenExeSurvivesRestart() throws Exception {
        AppRegistry r = registry();
        r.sync(List.of(new AppRegistry.Found("steam", "1", "G", null, null)));
        String appId = r.visible(false).get(0).appId();
        r.chooseExe(appId, "C:\\g\\g.exe");
        AppRegistry reloaded = registry();
        reloaded.sync(List.of(new AppRegistry.Found("steam", "1", "G", null, null)));
        assertEquals("C:\\g\\g.exe", reloaded.find(appId).orElseThrow().exePath());
    }

    @Test
    void chooseExeForUnknownAppFails() throws Exception {
        AppRegistry r = registry();
        assertThrows(IllegalArgumentException.class, () -> r.chooseExe("нет-такого", "C:\\x.exe"));
    }}
