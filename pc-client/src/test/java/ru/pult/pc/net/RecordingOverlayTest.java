package ru.pult.pc.net;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Таймер индикатора записи (версия 1.16). */
class RecordingOverlayTest {

    @Test
    void elapsedUnderHourShowsMinutesAndSeconds() {
        assertEquals("00:00", RecordingOverlay.formatElapsed(0));
        assertEquals("00:09", RecordingOverlay.formatElapsed(9_400));
        assertEquals("01:05", RecordingOverlay.formatElapsed(65_000));
    }

    @Test
    void elapsedOverHourShowsHours() {
        assertEquals("1:00:00", RecordingOverlay.formatElapsed(3_600_000));
        assertEquals("2:03:04", RecordingOverlay.formatElapsed(7_384_000));
    }

    @Test
    void negativeElapsedIsZero() {
        assertEquals("00:00", RecordingOverlay.formatElapsed(-500));
    }

    @Test
    void recordingTextContainsProcessAndTimer() {
        assertEquals("\u25CF REC 00:12  Notepad", RecordingOverlay.recordingText("Notepad", 12_000));
    }
}