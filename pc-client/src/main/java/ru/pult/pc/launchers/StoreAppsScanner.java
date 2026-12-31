package ru.pult.pc.launchers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Сборщик приложений Microsoft Store и классических программ из shell:AppsFolder
 * (docs/protocol.md, раздел 9.1, источник store). Использует Get-StartApps.
 * Запуск — через AUMID (explorer.exe shell:AppsFolder\&lt;AUMID&gt;).
 */
public final class StoreAppsScanner {

    private static final Logger LOG = Logger.getLogger(StoreAppsScanner.class.getName());

    /** Запись приложения: отображаемое имя и AUMID. */
    public record StoreApp(String name, String aumid) {
        public StoreApp {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(aumid, "aumid");
        }
    }

    private final ObjectMapper mapper;

    public StoreAppsScanner(ObjectMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    /** Все записи из shell:AppsFolder. Пустой список, если PowerShell недоступен. */
    public List<StoreApp> scan() {
        try {
            return scanOrThrow();
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Не удалось получить список приложений из shell:AppsFolder", e);
            return List.of();
        }
    }

    /** То же, но ошибка выбрасывается: вызывающий решает, можно ли синхронизировать реестр. */
    public List<StoreApp> scanOrThrow() throws IOException, InterruptedException {
        String json = runPowerShell("Get-StartApps | Select-Object Name,AppID | ConvertTo-Json -Compress");
        return parse(json);
    }

    /** Разбор JSON от PowerShell. Записи без имени или AppID пропускаются. */
    public List<StoreApp> parse(String json) throws IOException {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        JsonNode root = mapper.readTree(json);
        List<StoreApp> apps = new ArrayList<>();
        if (root.isArray()) {
            for (JsonNode node : root) {
                addIfValid(node, apps);
            }
        } else if (root.isObject()) {
            addIfValid(root, apps);
        }
        return apps;
    }

    private void addIfValid(JsonNode node, List<StoreApp> apps) {
        String name = node.path("Name").asText("").trim();
        String aumid = node.path("AppID").asText("").trim();
        if (name.isEmpty() || aumid.isEmpty()) {
            return;
        }
        apps.add(new StoreApp(name, aumid));
    }

    private static String runPowerShell(String script) throws IOException, InterruptedException {
        Process process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script)
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        if (!process.waitFor(30, TimeUnit.SECONDS) || process.exitValue() != 0) {
            throw new IOException("PowerShell завершился с ошибкой: " + output);
        }
        return output;
    }
}
