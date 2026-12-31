package ru.pult.pc.launchers;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Скрипт получения иконки: крупный размер и масштаб до 128 (этап 3, раздел 4.4). */
class IconExtractorTest {

    @Test
    void scriptRequestsJumboIconAndScalesTo128() {
        String script = IconExtractor.buildScript(Path.of("C:\\App\\app.exe"), Path.of("C:\\tmp\\x.png"));
        assertTrue(script.contains("SHGetImageList"), "крупный список значков");
        assertTrue(script.contains("46EB5926-582E-4017-9FDF-E8998DAA0950"), "SHIL_JUMBO");
        assertTrue(script.contains("New-Object System.Drawing.Bitmap 128,128"), "итог 128×128");
        assertTrue(script.contains("HighQualityBicubic"), "высокое качество масштаба");
    }

    @Test
    void pathWithQuoteIsEscapedForPowerShell() {
        String script = IconExtractor.buildScript(Path.of("C:\\it's\\app.exe"), Path.of("C:\\tmp\\x.png"));
        assertTrue(script.contains("it''s"), "одинарная кавычка в пути экранирована");
    }

    @Test
    void missingExeGivesEmpty() {
        assertTrue(IconExtractor.fromExeCached(Path.of("C:\\definitely\\missing.exe")).isEmpty());
    }

    @Test
    void defaultIconIsRealPng() {
        var icon = IconExtractor.defaultIcon();
        assertEquals("default", icon.iconHash());
        byte[] bytes = java.util.Base64.getDecoder().decode(icon.pngBase64());
        // сигнатура PNG
        assertEquals((byte) 0x89, bytes[0]);
        assertEquals((byte) 'P', bytes[1]);
    }
}