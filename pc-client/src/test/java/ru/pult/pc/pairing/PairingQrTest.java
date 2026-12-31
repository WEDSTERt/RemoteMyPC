package ru.pult.pc.pairing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class PairingQrTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final Instant now = Instant.parse("2026-12-30T12:00:00Z");
    private final PairingQr qr = new PairingQr(mapper, Clock.fixed(now, ZoneOffset.UTC));

    @Test
    void uriHasPultScheme() {
        String uri = qr.buildUri("192.168.1.50", null, 8765, "ab".repeat(32), "482915", "DESKTOP");
        assertTrue(uri.startsWith("pult://pair?d="));
    }

    @Test
    void payloadContainsAllProtocolFields() throws Exception {
        String uri = qr.buildUri("192.168.1.50", "desktop.ts.net", 8765, "ab".repeat(32), "482915", "DESKTOP");
        JsonNode p = mapper.readTree(PairingQr.decodePayload(uri));
        assertEquals(1, p.get("v").asInt());
        assertEquals("192.168.1.50", p.get("host").asText());
        assertEquals("desktop.ts.net", p.get("tailscaleHost").asText());
        assertEquals(8765, p.get("port").asInt());
        assertEquals("ab".repeat(32), p.get("fingerprint").asText());
        assertEquals("482915", p.get("pairingCode").asText());
        assertEquals("DESKTOP", p.get("serverName").asText());
        assertTrue(p.has("expiresAt"));
    }

    @Test
    void expiresAtIsTwoMinutesAhead() throws Exception {
        String uri = qr.buildUri("192.168.1.50", null, 8765, "ab".repeat(32), "000001", "PC");
        JsonNode p = mapper.readTree(PairingQr.decodePayload(uri));
        assertEquals(now.plusSeconds(120).getEpochSecond(), p.get("expiresAt").asLong());
    }

    @Test
    void nullAddressesAreExplicitNull() throws Exception {
        String uri = qr.buildUri(null, null, 8765, "ab".repeat(32), "000002", "PC");
        JsonNode p = mapper.readTree(PairingQr.decodePayload(uri));
        assertTrue(p.get("host").isNull());
        assertTrue(p.get("tailscaleHost").isNull());
    }

    @Test
    void pairingCodeIsSixDigits() {
        for (int i = 0; i < 50; i++) {
            assertTrue(qr.newPairingCode().matches("\\d{6}"));
        }
    }

    @Test
    void decodeRejectsWrongScheme() {
        assertThrows(IllegalArgumentException.class, () -> PairingQr.decodePayload("https://x"));
    }
}
