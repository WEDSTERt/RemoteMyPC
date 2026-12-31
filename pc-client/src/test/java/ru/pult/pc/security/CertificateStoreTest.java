package ru.pult.pc.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;

import static org.junit.jupiter.api.Assertions.*;

class CertificateStoreTest {

    @TempDir
    Path dir;

    private static final char[] PASS = "test-pass-123".toCharArray();

    @Test
    void createsKeystoreOnFirstLoad() throws Exception {
        CertificateStore store = new CertificateStore(dir, PASS);
        assertFalse(Files.exists(store.file()));
        KeyStore ks = store.loadOrCreate();
        assertTrue(Files.exists(store.file()));
        assertNotNull(ks.getCertificate("pult-server"));
    }

    @Test
    void fingerprintIsStableAcrossReloads() throws Exception {
        CertificateStore store = new CertificateStore(dir, PASS);
        String first = store.serverFingerprint();
        String second = new CertificateStore(dir, PASS).serverFingerprint();
        assertEquals(first, second, "Сертификат должен сохраняться между перезапусками");
    }

    @Test
    void fingerprintIs64HexChars() throws Exception {
        String fp = new CertificateStore(dir, PASS).serverFingerprint();
        assertEquals(64, fp.length());
        assertTrue(fp.matches("[0-9a-f]{64}"), "Отпечаток — SHA-256 в hex нижнего регистра");
    }

    @Test
    void fingerprintMatchesSha256OfDer() throws Exception {
        CertificateStore store = new CertificateStore(dir, PASS);
        Certificate cert = store.loadOrCreate().getCertificate("pult-server");
        String expected = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
        assertEquals(expected, CertificateStore.fingerprint(cert));
    }

    @Test
    void wrongPasswordFailsToLoad() throws Exception {
        new CertificateStore(dir, PASS).loadOrCreate();
        CertificateStore wrong = new CertificateStore(dir, "другой".toCharArray());
        assertThrows(Exception.class, wrong::loadOrCreate);
    }
}
