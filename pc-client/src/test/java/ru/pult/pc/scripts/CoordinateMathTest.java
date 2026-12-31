package ru.pult.pc.scripts;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Проценты клиентской области окна (протокол 8.1). */
class CoordinateMathTest {

    @Test
    void topLeftCornerIsZeroZero() {
        double[] p = CoordinateMath.toPercent(100, 200, 100, 200, 800, 600);
        assertEquals(0.0, p[0]);
        assertEquals(0.0, p[1]);
    }

    @Test
    void centerIsFiftyFifty() {
        double[] p = CoordinateMath.toPercent(500, 500, 100, 200, 800, 600);
        assertEquals(50.0, p[0]);
        assertEquals(50.0, p[1]);
    }

    @Test
    void positionOutsideClientIsClampedToRange() {
        double[] p = CoordinateMath.toPercent(5000, -300, 100, 200, 800, 600);
        assertEquals(100.0, p[0]);
        assertEquals(0.0, p[1]);
    }

    @Test
    void resultIsRoundedToOneDecimal() {
        double[] p = CoordinateMath.toPercent(101, 201, 100, 200, 300, 300);
        assertEquals(0.3, p[0]);
        assertEquals(0.3, p[1]);
    }

    @Test
    void emptyClientAreaRejected() {
        assertThrows(IllegalArgumentException.class, () -> CoordinateMath.toPercent(1, 1, 0, 0, 0, 10));
    }

    @Test
    void insideDetectsClientArea() {
        assertTrue(CoordinateMath.inside(100, 200, 100, 200, 800, 600));
        assertFalse(CoordinateMath.inside(99, 200, 100, 200, 800, 600));
        assertFalse(CoordinateMath.inside(100, 801, 100, 200, 800, 600));
    }
}