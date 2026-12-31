package ru.pult.pc.net;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Optional;

/**
 * Адрес ПК в Tailscale (docs/protocol.md, раздел 4.2: tailscaleHost).
 * Читает `tailscale status --json`; если Tailscale не установлен или не в сети — пусто.
 */
public final class TailscaleInfo {

    private final ObjectMapper mapper;

    public TailscaleInfo(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /** DNS-имя ПК в tailnet без точки на конце, например marat.tail699e93.ts.net. */
    public Optional<String> dnsName() {
        return status().map(root -> root.path("Self").path("DNSName").asText(""))
                .map(s -> s.endsWith(".") ? s.substring(0, s.length() - 1) : s)
                .filter(s -> !s.isBlank());
    }

    /** IPv4-адрес ПК в tailnet, например 100.116.155.27. */
    public Optional<String> ipv4() {
        return status().map(root -> root.path("Self").path("TailscaleIPs"))
                .filter(JsonNode::isArray)
                .flatMap(ips -> {
                    for (JsonNode ip : ips) {
                        String text = ip.asText("");
                        if (text.startsWith("100.")) {
                            return Optional.of(text);
                        }
                    }
                    return Optional.empty();
                });
    }

    private Optional<JsonNode> status() {
        try {
            Process process = new ProcessBuilder(executable(), "status", "--json")
                    .redirectErrorStream(false)
                    .start();
            byte[] out = process.getInputStream().readAllBytes();
            if (!process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS) || process.exitValue() != 0) {
                return Optional.empty();
            }
            return Optional.of(mapper.readTree(out));
        } catch (Exception e) {
            return Optional.empty();
        }
    }
    /** Путь к tailscale.exe: сначала стандартная установка, затем PATH. */
    private static String executable() {
        java.nio.file.Path installed = java.nio.file.Path.of(
                System.getenv().getOrDefault("ProgramFiles", "C:\\Program Files"),
                "Tailscale", "tailscale.exe");
        return java.nio.file.Files.exists(installed) ? installed.toString() : "tailscale";
    }
}
