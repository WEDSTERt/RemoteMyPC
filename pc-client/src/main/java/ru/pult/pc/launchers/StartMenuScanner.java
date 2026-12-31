package ru.pult.pc.launchers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Сборщик программ из меню «Пуск» (docs/protocol.md, раздел 9.1, источник startmenu).
 * Все .lnk разбираются одним процессом PowerShell (WScript.Shell), а не по одному:
 * запуск PowerShell на каждый ярлык занимает около секунды, а ярлыков бывает сотни.
 * Битые записи пропускаются с предупреждением (раздел 9.6).
 */
public final class StartMenuScanner {

    private static final Logger LOG = Logger.getLogger(StartMenuScanner.class.getName());

    /** Запись ярлыка: имя, целевой исполняемый файл, аргументы. */
    public record Shortcut(String name, Path target, String arguments, Path shortcutPath) {
        public Shortcut {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(shortcutPath, "shortcutPath");
        }
    }

    private final ObjectMapper mapper;
    private final List<Path> roots;

    /** Каталоги «Пуска» по умолчанию: пользовательский и общий. */
    public StartMenuScanner(ObjectMapper mapper) {
        this(mapper, defaultRoots());
    }

    public StartMenuScanner(ObjectMapper mapper, List<Path> roots) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.roots = List.copyOf(roots);
    }

    static List<Path> defaultRoots() {
        List<Path> result = new ArrayList<>();
        Optional.ofNullable(System.getenv("APPDATA"))
                .ifPresent(a -> result.add(Path.of(a, "Microsoft", "Windows", "Start Menu", "Programs")));
        Optional.ofNullable(System.getenv("ProgramData"))
                .ifPresent(p -> result.add(Path.of(p, "Microsoft", "Windows", "Start Menu", "Programs")));
        return result;
    }

    /** Все .lnk из каталогов «Пуска» одним вызовом PowerShell. */
    public List<Shortcut> scan() {
        List<Path> lnks = new ArrayList<>();
        for (Path root : roots) {
            if (!Files.isDirectory(root)) {
                continue;
            }
            try (Stream<Path> files = Files.walk(root)) {
                files.filter(p -> p.toString().toLowerCase().endsWith(".lnk")).forEach(lnks::add);
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Не удалось прочитать каталог «Пуска»: " + root, e);
            }
        }
        if (lnks.isEmpty()) {
            return List.of();
        }
        try {
            return readAll(lnks);
        } catch (IOException | InterruptedException e) {
            // Ошибка бросается наверх: пустой список здесь означал бы «программ нет»,
            // и реестр ложно пометил бы все записи как пропавшие.
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException("Разбор ярлыков «Пуска» не выполнен", e);
        }
    }

    /**
     * Разбор списка .lnk одним PowerShell-процессом. Путь передаётся через base64,
     * поэтому спецсимволы в именах ярлыков не ломают скрипт.
     */
    List<Shortcut> readAll(List<Path> lnks) throws IOException, InterruptedException {
        // Пути передаются через временный файл: командная строка Windows ограничена
        // 32 767 символами, а сотни ярлыков в base64 её переполняют (CreateProcess error=206).
        Path listFile = Files.createTempFile("pult-lnk-", ".txt");
        try {
            List<String> lines = new ArrayList<>();
            for (Path p : lnks) {
                lines.add(p.toAbsolutePath().toString());
            }
            Files.write(listFile, lines, StandardCharsets.UTF_8);
            String script = "$ws = New-Object -ComObject WScript.Shell;"
                    + "$out = foreach ($p in (Get-Content -LiteralPath '"
                    + listFile.toAbsolutePath().toString().replace("'", "''")
                    + "' -Encoding UTF8)) {"
                    + " try { $s = $ws.CreateShortcut([string]$p);"
                    + "  [pscustomobject]@{ Path=[string]$p; Target=[string]$s.TargetPath; Args=[string]$s.Arguments } } catch { } };"
                    + "$out | ConvertTo-Json -Compress";
            String json = runPowerShell(script);
            if (json.isBlank()) {
                return List.of();
            }
            JsonNode root = mapper.readTree(json);
            List<Shortcut> result = new ArrayList<>();
            if (root.isArray()) {
                for (JsonNode node : root) {
                    toShortcut(node).ifPresent(result::add);
                }
            } else if (root.isObject()) {
                toShortcut(root).ifPresent(result::add);
            }
            return result;
        } finally {
            Files.deleteIfExists(listFile);
        }
    }
    /** Преобразование одной записи. Пусто, если ярлык не указывает на существующий exe. */
    Optional<Shortcut> toShortcut(JsonNode node) {
        String lnkPath = node.path("Path").asText("");
        String target = node.path("Target").asText("");
        if (lnkPath.isBlank() || target.isBlank() || !target.toLowerCase().endsWith(".exe")) {
            return Optional.empty();
        }
        Path exe = Path.of(target);
        if (!Files.exists(exe)) {
            return Optional.empty();
        }
        Path lnk = Path.of(lnkPath);
        String name = lnk.getFileName().toString();
        name = name.substring(0, name.length() - 4);
        return Optional.of(new Shortcut(name, exe, node.path("Args").asText(""), lnk));
    }

    private static String runPowerShell(String script) throws IOException, InterruptedException {
        Process process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script)
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        if (!process.waitFor(60, TimeUnit.SECONDS) || process.exitValue() != 0) {
            throw new IOException("PowerShell завершился с ошибкой: " + output);
        }
        return output;
    }
}
