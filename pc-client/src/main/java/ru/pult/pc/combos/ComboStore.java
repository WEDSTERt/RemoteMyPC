package ru.pult.pc.combos;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/** Хранилище комбинаций: один JSON-файл на комбинацию в каталоге combos. */
public final class ComboStore {

    private final Path dir;
    private final ObjectMapper mapper;

    public ComboStore(Path dir, ObjectMapper mapper) throws IOException {
        this.dir = Objects.requireNonNull(dir, "dir");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        Files.createDirectories(dir);
    }

    public List<Combo> all() throws IOException {
        List<Combo> result = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                Optional<Combo> c = read(p);
                c.ifPresent(result::add);
            }
        }
        return result;
    }

    public Optional<Combo> find(String comboId) throws IOException {
        Path p = dir.resolve(comboId + ".json");
        return Files.exists(p) ? read(p) : Optional.empty();
    }

    /** Сохраняет комбинацию. Ошибки проверки — исключение с текстом первой ошибки. */
    public void save(Combo combo) throws IOException {
        List<String> errors = combo.validate();
        if (!errors.isEmpty()) {
            throw new IOException(errors.get(0));
        }
        ObjectNode root = mapper.createObjectNode();
        root.put("comboId", combo.comboId());
        root.put("name", combo.name());
        ArrayNode steps = root.putArray("steps");
        for (Combo.Step s : combo.steps()) {
            ObjectNode n = steps.addObject();
            n.put("type", s.type());
            if (s.appId() != null) n.put("appId", s.appId());
            if (s.scriptId() != null) n.put("scriptId", s.scriptId());
            if (s.ms() != null) n.put("ms", s.ms());
        }
        Files.writeString(dir.resolve(combo.comboId() + ".json"),
                mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root), StandardCharsets.UTF_8);
    }

    public void delete(String comboId) throws IOException {
        if (!comboId.matches("[a-z0-9][a-z0-9-]{0,63}")) {
            throw new IOException("Недопустимый идентификатор комбинации: " + comboId);
        }
        Files.deleteIfExists(dir.resolve(comboId + ".json"));
    }

    private Optional<Combo> read(Path p) throws IOException {
        try {
            JsonNode root = mapper.readTree(Files.readString(p, StandardCharsets.UTF_8));
            List<Combo.Step> steps = new ArrayList<>();
            for (JsonNode n : root.path("steps")) {
                steps.add(new Combo.Step(text(n, "type"), text(n, "appId"), text(n, "scriptId"),
                        n.hasNonNull("ms") ? n.get("ms").asInt() : null));
            }
            return Optional.of(new Combo(text(root, "comboId"), text(root, "name"), steps));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private static String text(JsonNode n, String field) {
        return n.hasNonNull(field) ? n.get(field).asText() : null;
    }
}
