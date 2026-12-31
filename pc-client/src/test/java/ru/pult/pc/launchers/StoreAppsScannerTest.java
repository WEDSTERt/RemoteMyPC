package ru.pult.pc.launchers;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Разбор вывода Get-StartApps на фикстурах (docs/protocol.md, раздел 9.1, store). */
class StoreAppsScannerTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final StoreAppsScanner scanner = new StoreAppsScanner(mapper);

    @Test
    void parsesArrayOfApps() throws Exception {
        String json = """
                [
                  {"Name":"Калькулятор","AppID":"Microsoft.WindowsCalculator_8wekyb3d8bbwe!App"},
                  {"Name":"Блокнот","AppID":"Microsoft.WindowsNotepad_8wekyb3d8bbwe!App"}
                ]
                """;
        List<StoreAppsScanner.StoreApp> apps = scanner.parse(json);
        assertEquals(2, apps.size());
        assertEquals("Калькулятор", apps.get(0).name());
        assertEquals("Microsoft.WindowsNotepad_8wekyb3d8bbwe!App", apps.get(1).aumid());
    }

    @Test
    void parsesSingleObjectWhenOnlyOneApp() throws Exception {
        String json = "{\"Name\":\"Погода\",\"AppID\":\"Microsoft.BingWeather_8wekyb3d8bbwe!App\"}";
        List<StoreAppsScanner.StoreApp> apps = scanner.parse(json);
        assertEquals(1, apps.size());
        assertEquals("Погода", apps.get(0).name());
    }

    @Test
    void skipsEntriesWithoutNameOrAumid() throws Exception {
        String json = """
                [
                  {"Name":"","AppID":"x!App"},
                  {"Name":"Без AUMID","AppID":""},
                  {"Name":"Нормальная","AppID":"ok!App"}
                ]
                """;
        List<StoreAppsScanner.StoreApp> apps = scanner.parse(json);
        assertEquals(1, apps.size());
        assertEquals("Нормальная", apps.get(0).name());
    }

    @Test
    void emptyOutputGivesEmptyList() throws Exception {
        assertTrue(scanner.parse("").isEmpty());
        assertTrue(scanner.parse("   ").isEmpty());
    }

    @Test
    void invalidJsonThrows() {
        assertThrows(Exception.class, () -> scanner.parse("не json"));
    }
}
