package ru.pult.pc.scripts;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Хранилище сценариев: один JSON-файл на сценарий в каталоге scripts (раздел 8).
 * Битые и невалидные файлы пропускаются с предупреждением, список не останавливается.
 */
public final class ScriptStore {

    private static final Logger LOG = Logger.getLogger(ScriptStore.class.getName());

    private final Path dir;
    private final ObjectMapper mapper;
    private final Map<String, Script> scripts = new ConcurrentHashMap<>();

    public ScriptStore(Path dir, ObjectMapper mapper) throws IOException {
        this.dir = Objects.requireNonNull(dir, "dir");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        Files.createDirectories(dir);
        reload();
    }

    /** Сохраняет сценарий в каталог и перечитывает хранилище (этап 6: редактор). */
    public synchronized void save(String fileName, com.fasterxml.jackson.databind.JsonNode json) throws IOException {
        if (fileName == null || !fileName.matches("[a-z0-9][a-z0-9-]{0,63}\\.json")) {
            throw new IOException("Недопустимое имя файла сценария: " + fileName);
        }
        Files.writeString(dir.resolve(fileName), mapper.writerWithDefaultPrettyPrinter().writeValueAsString(json),
                StandardCharsets.UTF_8);
        reload();
    }

    /** Удаляет сценарий: файл и запись в памяти (версия 1.16: удаление из редактора). */
    public synchronized void delete(String scriptId) throws IOException {
        if (scriptId == null || !scriptId.matches("[a-z0-9][a-z0-9-]{0,63}")) {
            throw new IOException("Недопустимый идентификатор сценария: " + scriptId);
        }
        Files.deleteIfExists(dir.resolve(scriptId + ".json"));
        scripts.remove(scriptId);
    }
    /** Каталог сценариев (для открытия в проводнике). */
    public Path directory() {
        return dir;
    }
    /** Перечитывает каталог. Возвращает число загруженных сценариев. */
    public synchronized int reload() throws IOException {
        scripts.clear();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".json")).toList()) {
                try {
                    Script script = Script.parse(mapper, Files.readString(file, StandardCharsets.UTF_8));
                    List<String> errors = ScriptValidator.validate(script);
                    if (errors.isEmpty()) {
                        scripts.put(script.scriptId(), script);
                    } else {
                        LOG.warning("Сценарий " + file.getFileName() + " пропущен: " + String.join("; ", errors));
                    }
                } catch (Exception e) {
                    LOG.log(Level.WARNING, "Сценарий " + file.getFileName() + " пропущен: битый файл", e);
                }
            }
        }
        return scripts.size();
    }

    public Script find(String scriptId) {
        return scripts.get(scriptId);
    }

    /** Все сценарии (или только для программы). Отсортированы по имени. */
    public List<Script> all(String appId) {
        List<Script> result = new ArrayList<>();
        for (Script s : scripts.values()) {
            if (appId == null || appId.equals(s.appId())) {
                result.add(s);
            }
        }
        result.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        return result;
    }
}
