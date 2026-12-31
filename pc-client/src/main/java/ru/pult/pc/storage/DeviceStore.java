package ru.pult.pc.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Список сопряжённых устройств (docs/protocol.md, раздел 4.1).
 * На ПК хранится только sha256(token), сам токен не сохраняется.
 * Файл devices.json переживает перезапуск приложения.
 */
public final class DeviceStore {

    /** Одна запись устройства. */
    public record Device(String deviceId, String deviceName, String tokenHash,
                         String protocolVersion, Instant pairedAt, boolean revoked) {
        public Device {
            Objects.requireNonNull(deviceId, "deviceId");
            Objects.requireNonNull(tokenHash, "tokenHash");
        }

        public Device withRevoked(boolean value) {
            return new Device(deviceId, deviceName, tokenHash, protocolVersion, pairedAt, value);
        }
    }

    private final Path file;
    private final ObjectMapper mapper;
    private final List<Device> devices = new ArrayList<>();

    public DeviceStore(Path file, ObjectMapper mapper) throws IOException {
        this.file = Objects.requireNonNull(file, "file");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        load();
    }

    /** Найти устройство по идентификатору. */
    public synchronized Optional<Device> find(String deviceId) {
        return devices.stream().filter(d -> d.deviceId().equals(deviceId)).findFirst();
    }

    /** Добавить или заменить запись устройства и сохранить на диск. */
    public synchronized void put(Device device) throws IOException {
        devices.removeIf(d -> d.deviceId().equals(device.deviceId()));
        devices.add(device);
        save();
    }

    /** Отозвать устройство (сопряжение сохраняется, но auth больше не проходит). */
    public synchronized boolean revoke(String deviceId) throws IOException {
        for (int i = 0; i < devices.size(); i++) {
            Device d = devices.get(i);
            if (d.deviceId().equals(deviceId)) {
                devices.set(i, d.withRevoked(true));
                save();
                return true;
            }
        }
        return false;
    }

    /** Копия списка для отображения и тестов. */
    public synchronized List<Device> all() {
        return List.copyOf(devices);
    }

    private void load() throws IOException {
        if (!Files.exists(file)) {
            return;
        }
        ArrayNode root = (ArrayNode) mapper.readTree(Files.readString(file));
        for (var node : root) {
            devices.add(new Device(
                    node.get("deviceId").asText(),
                    node.get("deviceName").asText(),
                    node.get("tokenHash").asText(),
                    node.get("protocolVersion").asText(),
                    Instant.parse(node.get("pairedAt").asText()),
                    node.get("revoked").asBoolean()));
        }
    }

    private void save() throws IOException {
        ArrayNode root = mapper.createArrayNode();
        for (Device d : devices) {
            ObjectNode n = root.addObject();
            n.put("deviceId", d.deviceId());
            n.put("deviceName", d.deviceName());
            n.put("tokenHash", d.tokenHash());
            n.put("protocolVersion", d.protocolVersion());
            n.put("pairedAt", d.pairedAt().toString());
            n.put("revoked", d.revoked());
        }
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root));
        Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    }
}
