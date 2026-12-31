package ru.pult.pc.security;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;

/**
 * Хранилище сертификата сервера (PKCS12).
 * Сертификат создаётся один раз и сохраняется между перезапусками.
 * Отпечаток — SHA-256 DER-кодировки сертификата (docs/protocol.md, раздел 1).
 */
public final class CertificateStore {

    private static final String ALIAS = "pult-server";
    private static final String FILE_NAME = "server.p12";
    private static final String PASSWORD_ENV = "PULT_KEYSTORE_PASS";

    private final Path file;
    private final char[] password;

    /**
     * @param directory каталог данных (например, %APPDATA%\Pult)
     * @param password  пароль PKCS12
     */
    public CertificateStore(Path directory, char[] password) {
        this.file = Objects.requireNonNull(directory, "directory").resolve(FILE_NAME);
        this.password = Objects.requireNonNull(password, "password").clone();
    }

    /** Возвращает существующий keystore или создаёт новый через keytool. */
    public KeyStore loadOrCreate() throws IOException {
        if (!Files.exists(file)) {
            Files.createDirectories(file.getParent());
            generate();
        }
        try (var in = Files.newInputStream(file)) {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(in, password);
            return ks;
        } catch (Exception e) {
            throw new IOException("Не удалось прочитать хранилище сертификата", e);
        }
    }

    /** SHA-256 DER-кодировки сертификата, hex в нижнем регистре без разделителей. */
    public static String fingerprint(Certificate certificate) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded());
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("Не удалось вычислить отпечаток сертификата", e);
        }
    }

    /** Отпечаток сертификата сервера из хранилища. */
    public String serverFingerprint() throws IOException {
        KeyStore ks = loadOrCreate();
        try {
            return fingerprint(ks.getCertificate(ALIAS));
        } catch (java.security.KeyStoreException e) {
            throw new IOException("Сертификат сервера не найден", e);
        }
    }

    /** Путь к файлу хранилища. */
    public Path file() {
        return file;
    }

    /**
     * Пароль передаётся через переменную окружения дочернего процесса,
     * а не через аргументы командной строки: аргументы видны в списке процессов.
     */
    private void generate() throws IOException {
        ProcessBuilder pb = new ProcessBuilder(
                "keytool",
                "-genkeypair",
                "-alias", ALIAS,
                "-keyalg", "EC",
                "-keysize", "256",
                "-sigalg", "SHA256withECDSA",
                "-validity", "3650",
                "-dname", "CN=Pult PC Server, O=Pult",
                "-storetype", "PKCS12",
                "-keystore", file.toAbsolutePath().toString(),
                "-storepass:env", PASSWORD_ENV,
                "-keypass:env", PASSWORD_ENV
        );
        pb.environment().putAll(Map.of(PASSWORD_ENV, new String(password)));
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output;
        try (var in = process.getInputStream()) {
            output = new String(in.readAllBytes());
        }
        try {
            if (process.waitFor() != 0) {
                throw new IOException("keytool завершился с ошибкой: " + output.trim());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Генерация сертификата прервана", e);
        }
    }
}
