package ru.pult.pc.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;

/**
 * Пароль PKCS12, защищённый DPAPI (Windows Data Protection).
 * Файл может расшифровать только тот пользователь Windows, который его создал.
 * Расшифровка и шифрование выполняются через штатный PowerShell (ProtectedData).
 */
public final class KeystorePassword {

    private static final String FILE_NAME = "keystore.pass.dpapi";
    private static final int PASSWORD_BYTES = 32;

    private final Path file;

    public KeystorePassword(Path directory) {
        this.file = Objects.requireNonNull(directory, "directory").resolve(FILE_NAME);
    }

    /** Возвращает пароль, при первом запуске генерирует и сохраняет его. */
    public char[] loadOrCreate() throws IOException {
        if (Files.exists(file)) {
            return unprotect(Files.readString(file, StandardCharsets.UTF_8).trim());
        }
        Files.createDirectories(file.getParent());
        byte[] random = new byte[PASSWORD_BYTES];
        new SecureRandom().nextBytes(random);
        String password = Base64.getEncoder().encodeToString(random);
        Files.writeString(file, protect(password), StandardCharsets.UTF_8);
        return password.toCharArray();
    }

    private static String protect(String plain) throws IOException {
        String base64 = Base64.getEncoder().encodeToString(plain.getBytes(StandardCharsets.UTF_8));
        return runPowerShell(
                "$b = [Convert]::FromBase64String('" + base64 + "');"
                        + "$e = [System.Security.Cryptography.ProtectedData]::Protect($b, $null, 'CurrentUser');"
                        + "[Convert]::ToBase64String($e)");
    }

    private static char[] unprotect(String encryptedBase64) throws IOException {
        String plainBase64 = runPowerShell(
                "$e = [Convert]::FromBase64String('" + encryptedBase64 + "');"
                        + "$b = [System.Security.Cryptography.ProtectedData]::Unprotect($e, $null, 'CurrentUser');"
                        + "[Convert]::ToBase64String($b)");
        return new String(Base64.getDecoder().decode(plainBase64), StandardCharsets.UTF_8).toCharArray();
    }

    private static String runPowerShell(String script) throws IOException {
        Process process = new ProcessBuilder(
                "powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
                "Add-Type -AssemblyName System.Security; " + script)
                .redirectErrorStream(true)
                .start();
        String output;
        try (var in = process.getInputStream()) {
            output = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
        }
        try {
            if (process.waitFor() != 0) {
                throw new IOException("DPAPI: ошибка PowerShell: " + output);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("DPAPI: операция прервана", e);
        }
        return output;
    }
}
