package ru.pult.pc.net;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProtocolVersionTest {

    @Test
    void parsesMajorAndMinor() {
        ProtocolVersion v = ProtocolVersion.parse("1.3");
        assertEquals(1, v.major());
        assertEquals(3, v.minor());
        assertEquals("1.3", v.toString());
    }

    @Test
    void sameMajorIsCompatible() {
        assertTrue(ProtocolVersion.parse("1.0").compatibleWith(ProtocolVersion.parse("1.9")));
    }

    @Test
    void differentMajorIsIncompatible() {
        assertFalse(ProtocolVersion.parse("2.0").compatibleWith(ProtocolVersion.CURRENT));
    }

    @Test
    void rejectsWrongFormat() {
        assertThrows(IllegalArgumentException.class, () -> ProtocolVersion.parse("1"));
        assertThrows(IllegalArgumentException.class, () -> ProtocolVersion.parse("1.2.3"));
        assertThrows(IllegalArgumentException.class, () -> ProtocolVersion.parse("a.b"));
        assertThrows(IllegalArgumentException.class, () -> ProtocolVersion.parse(""));
    }

    @Test
    void rejectsNegative() {
        assertThrows(IllegalArgumentException.class, () -> new ProtocolVersion(-1, 0));
    }

    @Test
    void currentIsOneThree() {
        assertEquals("1.3", ProtocolVersion.CURRENT.toString());
    }
}
