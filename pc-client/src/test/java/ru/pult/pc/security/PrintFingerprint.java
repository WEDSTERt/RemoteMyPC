package ru.pult.pc.security;

import java.nio.file.Path;

/** Печатает отпечаток сертификата сервера (для ручной проверки этапа 1). Не входит в продукт. */
public final class PrintFingerprint {

    private PrintFingerprint() {
    }

    public static void main(String[] args) throws Exception {
        Path dir = Path.of(System.getenv("APPDATA"), "Pult");
        char[] password = new KeystorePassword(dir).loadOrCreate();
        System.out.println(new CertificateStore(dir, password).serverFingerprint());
    }
}
