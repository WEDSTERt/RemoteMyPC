package ru.pult.pc.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Реестр программ (docs/protocol.md, раздел 9.5 и 9.6).
 * appId присваивается один раз и сохраняется; при сканировании найденные объекты
 * сопоставляются с существующими записями. Пропавшие программы помечаются missing,
 * а не удаляются. name и hidden при сканировании не перезаписываются.
 */
public final class AppRegistry {

    /** Запись программы во внутреннем формате ПК. */
    public record App(String appId, String name, String source, String key, String exePath,
                      String launchArg, boolean hidden, boolean runAsAdmin, boolean missing,
                      String renamedFrom, long addedAt) {
        public App {
            Objects.requireNonNull(appId, "appId");
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(key, "key");
        }

        App withName(String value) {
            return new App(appId, value, source, key, exePath, launchArg, hidden, runAsAdmin,
                    missing, renamedFrom, addedAt);
        }

        App withHidden(boolean value) {
            return new App(appId, name, source, key, exePath, launchArg, value, runAsAdmin,
                    missing, renamedFrom, addedAt);
        }

        App withMissing(boolean value) {
            return new App(appId, name, source, key, exePath, launchArg, hidden, runAsAdmin,
                    value, renamedFrom, addedAt);
        }

        App withExePath(String value) {
            return new App(appId, name, source, key, value, launchArg, hidden, runAsAdmin,
                    missing, renamedFrom, addedAt);
        }

        App withRunAsAdmin(boolean value) {
            return new App(appId, name, source, key, exePath, launchArg, hidden, value,
                    missing, renamedFrom, addedAt);
        }
    }

    /** Найденный при сканировании объект, ещё не сопоставленный с записью. */
    public record Found(String source, String key, String name, String exePath, String launchArg) {
        public Found {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(name, "name");
        }
    }

    private static final SecureRandom RANDOM = new SecureRandom();

    private final Path file;
    private final ObjectMapper mapper;
    private final List<App> apps = new ArrayList<>();
    private final java.util.Map<String, String> chosenExe = new java.util.HashMap<>();
    private final Path choicesFile;
    private long revision;

    public AppRegistry(Path file, ObjectMapper mapper) throws IOException {
        this.file = Objects.requireNonNull(file, "file");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.choicesFile = file.resolveSibling("exe-choices.json");
        loadChoices();
        load();
    }

    /** Текущая ревизия списка (растёт при каждом изменении). */
    public synchronized long revision() {
        return revision;
    }

    /** Все записи, включая пропавшие и скрытые. */
    public synchronized List<App> all() {
        return List.copyOf(apps);
    }

    /** Записи для apps.list: без missing, без hidden, если не запрошено иное. */
    public synchronized List<App> visible(boolean includeHidden) {
        return apps.stream()
                .filter(a -> !a.missing())
                .filter(a -> includeHidden || !a.hidden())
                .toList();
    }

    public synchronized Optional<App> find(String appId) {
        return apps.stream().filter(a -> a.appId().equals(appId)).findFirst();
    }

    /**
     * Синхронизация с найденным списком (раздел 9.6).
     * Существующие записи сохраняют appId, name и hidden. Пропавшие получают missing=true.
     * Новые объекты получают новый appId.
     *
     * @return true, если список изменился (тогда revision увеличен)
     */
    public synchronized boolean sync(List<Found> found) throws IOException {
        boolean changed = false;
        List<App> next = new ArrayList<>();
        java.util.Set<String> matchedKeys = new java.util.HashSet<>();

        for (Found f : found) {
            String keyId = keyOf(f.source(), f.key());
            if (matchedKeys.contains(keyId)) {
                continue; // дубликат внутри одного прохода
            }
            Optional<App> existing = findByKey(f.source(), f.key());
            if (existing.isEmpty() && f.exePath() != null) {
                existing = findByExePath(f.exePath());
            }
            if (existing.isPresent()) {
                App prev = existing.get();
                App updated = prev.withMissing(false);
                // Выбор пользователя приоритетнее найденного exe и не сбрасывается (раздел 9.3a).
                String effective = chosenExe.getOrDefault(prev.appId(), f.exePath());
                if (effective != null && !effective.equals(prev.exePath())) {
                    updated = updated.withExePath(effective);
                }
                next.add(updated);
                matchedKeys.add(keyId);
            } else {
                String appId = newAppId(f.source());
                next.add(new App(appId, f.name(), f.source(), f.key(), f.exePath(), f.launchArg(),
                        false, false, false, null, System.currentTimeMillis() / 1000));
                matchedKeys.add(keyId);
                changed = true;
            }
        }

        for (App prev : apps) {
            if (!matchedKeys.contains(keyOf(prev.source(), prev.key()))) {
                // Записи окон и трея не приходят из сканирования: их не помечаем отсутствующими (версия 1.16).
                if ("window".equals(prev.source()) || "manual".equals(prev.source())) {
                    next.add(prev.missing() ? prev.withMissing(false) : prev);
                    if (prev.missing()) changed = true;
                } else if (!prev.missing()) {
                    next.add(prev.withMissing(true));
                    changed = true;
                } else {
                    next.add(prev);
                }
            }
        }

        if (!sameContent(apps, next)) {
            changed = true;
        }
        if (changed) {
            apps.clear();
            apps.addAll(next);
            revision++;
            save();
        }
        return changed;
    }

    /**
     * Пользователь выбрал основной exe игры (раздел 9.3a). Выбор хранится отдельно по appId
     * и не сбрасывается пересканированием.
     */
    public synchronized void chooseExe(String appId, String exePath) throws IOException {
        if (find(appId).isEmpty()) {
            throw new IllegalArgumentException("Программа не найдена: " + appId);
        }
        chosenExe.put(appId, exePath);
        saveChoices();
        applyChoice(appId, exePath);
        revision++;
        save();
    }

    /** Выбранный пользователем exe или null. */
    public synchronized String chosenExe(String appId) {
        return chosenExe.get(appId);
    }

    /** Выбор exe применяется к записи, если он есть. */
    private void applyChoice(String appId, String exePath) {
        for (int i = 0; i < apps.size(); i++) {
            if (apps.get(i).appId().equals(appId)) {
                apps.set(i, apps.get(i).withExePath(exePath));
                return;
            }
        }
    }
    /** Переименование на ПК: name меняется, appId нет. */
    public synchronized void rename(String appId, String newName) throws IOException {
        replace(appId, a -> a.withName(newName));
    }

    /** Скрыть или показать на ПК. */
    public synchronized void setHidden(String appId, boolean hidden) throws IOException {
        replace(appId, a -> a.withHidden(hidden));
    }

    /** Пометить программу как требующую запуска с правами администратора. */
    public synchronized void setRunAsAdmin(String appId, boolean runAsAdmin) throws IOException {
        replace(appId, a -> a.withRunAsAdmin(runAsAdmin));
    }

    private void replace(String appId, java.util.function.UnaryOperator<App> change) throws IOException {
        for (int i = 0; i < apps.size(); i++) {
            if (apps.get(i).appId().equals(appId)) {
                apps.set(i, change.apply(apps.get(i)));
                revision++;
                save();
                return;
            }
        }
        throw new IllegalArgumentException("Программа не найдена: " + appId);
    }

    private Optional<App> findByKey(String source, String key) {
        return apps.stream()
                .filter(a -> a.source().equals(source) && a.key().equals(key))
                .findFirst();
    }

    private Optional<App> findByExePath(String exePath) {
        return apps.stream()
                .filter(a -> exePath.equalsIgnoreCase(a.exePath()))
                .findFirst();
    }

    /** Стабильный appId: <source>-<короткий случайный идентификатор>, один раз на запись. */
    private String newAppId(String source) {
        byte[] bytes = new byte[6];
        RANDOM.nextBytes(bytes);
        return source + "-" + HexFormat.of().formatHex(bytes);
    }

    private static String keyOf(String source, String key) {
        return source + "\u0000" + key;
    }

    /** Сравнение без учёта порядка: по appId и полному содержимому записи. */
    private static boolean sameContent(List<App> a, List<App> b) {
        if (a.size() != b.size()) {
            return false;
        }
        java.util.Map<String, App> byId = new java.util.HashMap<>();
        for (App x : a) {
            byId.put(x.appId(), x);
        }
        for (App y : b) {
            if (!y.equals(byId.get(y.appId()))) {
                return false;
            }
        }
        return true;
    }

    private void loadChoices() throws IOException {
        if (!Files.exists(choicesFile)) {
            return;
        }
        var root = mapper.readTree(Files.readString(choicesFile));
        root.fields().forEachRemaining(e -> chosenExe.put(e.getKey(), e.getValue().asText()));
    }

    private void saveChoices() throws IOException {
        ObjectNode root = mapper.createObjectNode();
        chosenExe.forEach(root::put);
        Files.createDirectories(choicesFile.getParent());
        Path tmp = choicesFile.resolveSibling(choicesFile.getFileName() + ".tmp");
        Files.writeString(tmp, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root));
        Files.move(tmp, choicesFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
    private void load() throws IOException {
        if (!Files.exists(file)) {
            return;
        }
        ArrayNode root = (ArrayNode) mapper.readTree(Files.readString(file));
        for (var n : root) {
            apps.add(new App(
                    n.get("appId").asText(),
                    n.get("name").asText(),
                    n.get("source").asText(),
                    n.get("key").asText(),
                    n.hasNonNull("exePath") ? n.get("exePath").asText() : null,
                    n.hasNonNull("launchArg") ? n.get("launchArg").asText() : null,
                    n.get("hidden").asBoolean(),
                    n.get("runAsAdmin").asBoolean(),
                    n.get("missing").asBoolean(),
                    n.hasNonNull("renamedFrom") ? n.get("renamedFrom").asText() : null,
                    n.get("addedAt").asLong()));
        }
        revision = apps.isEmpty() ? 0 : 1;
    }

    private void save() throws IOException {
        ArrayNode root = mapper.createArrayNode();
        for (App a : apps) {
            ObjectNode n = root.addObject();
            n.put("appId", a.appId());
            n.put("name", a.name());
            n.put("source", a.source());
            n.put("key", a.key());
            if (a.exePath() != null) {
                n.put("exePath", a.exePath());
            } else {
                n.putNull("exePath");
            }
            if (a.launchArg() != null) {
                n.put("launchArg", a.launchArg());
            } else {
                n.putNull("launchArg");
            }
            n.put("hidden", a.hidden());
            n.put("runAsAdmin", a.runAsAdmin());
            n.put("missing", a.missing());
            if (a.renamedFrom() != null) {
                n.put("renamedFrom", a.renamedFrom());
            } else {
                n.putNull("renamedFrom");
            }
            n.put("addedAt", a.addedAt());
        }
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root));
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
