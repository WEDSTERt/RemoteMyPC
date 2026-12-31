package ru.pult.pc.net;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EnvelopeTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void parsesValidEnvelope() throws Exception {
        Envelope e = Envelope.parse(mapper,
                "{\"type\":\"auth\",\"requestId\":\"r1\",\"payload\":{\"protocolVersion\":\"1.3\"}}");
        assertEquals("auth", e.type());
        assertEquals("r1", e.requestId());
        assertEquals("1.3", e.payload().get("protocolVersion").asText());
    }

    @Test
    void missingPayloadBecomesEmptyObject() throws Exception {
        Envelope e = Envelope.parse(mapper, "{\"type\":\"apps.list\",\"requestId\":\"r2\"}");
        assertTrue(e.payload().isObject());
        assertEquals(0, e.payload().size());
    }

    @Test
    void rejectsInvalidJson() {
        assertThrows(Envelope.BadRequestException.class,
                () -> Envelope.parse(mapper, "{не json"));
    }

    @Test
    void rejectsNonObjectRoot() {
        assertThrows(Envelope.BadRequestException.class,
                () -> Envelope.parse(mapper, "[1,2,3]"));
    }

    @Test
    void rejectsMissingType() {
        assertThrows(Envelope.BadRequestException.class,
                () -> Envelope.parse(mapper, "{\"requestId\":\"r\",\"payload\":{}}"));
    }

    @Test
    void rejectsMissingRequestId() {
        assertThrows(Envelope.BadRequestException.class,
                () -> Envelope.parse(mapper, "{\"type\":\"auth\",\"payload\":{}}"));
    }

    @Test
    void rejectsBlankType() {
        assertThrows(Envelope.BadRequestException.class,
                () -> Envelope.parse(mapper, "{\"type\":\"  \",\"requestId\":\"r\",\"payload\":{}}"));
    }

    @Test
    void rejectsNonObjectPayload() {
        assertThrows(Envelope.BadRequestException.class,
                () -> Envelope.parse(mapper, "{\"type\":\"auth\",\"requestId\":\"r\",\"payload\":[1]}"));
    }

    @Test
    void serializationRoundTrip() throws Exception {
        ObjectNode payload = mapper.createObjectNode().put("x", 1);
        Envelope original = new Envelope("result", "r3", payload);
        Envelope parsed = Envelope.parse(mapper, original.toJson(mapper));
        assertEquals(original.type(), parsed.type());
        assertEquals(original.requestId(), parsed.requestId());
        assertEquals(1, parsed.payload().get("x").asInt());
    }

    @Test
    void errorEnvelopeCarriesCodeAndRequestId() {
        Envelope err = Envelope.error("r4", ErrorCode.UNKNOWN_TYPE, "нет", mapper);
        assertEquals("error", err.type());
        assertEquals("r4", err.requestId());
        assertEquals("UNKNOWN_TYPE", err.payload().get("code").asText());
        assertEquals("нет", err.payload().get("message").asText());
    }
}
