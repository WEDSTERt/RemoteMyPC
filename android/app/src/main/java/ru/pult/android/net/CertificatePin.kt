package ru.pult.android.net

import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.HexFormat

/**
 * Фиксация сертификата ПК по отпечатку SHA-256 DER (docs/protocol.md, раздел 1).
 * Доверие определяется только отпечатком; проверка имени хоста и цепочки CA не используется,
 * так как сертификат самоподписанный.
 */
object CertificatePin {

    /** Отпечаток — 64 hex-символа в нижнем регистре, пробелы и двоеточия допустимы при вводе. */
    fun normalize(raw: String): String? {
        val cleaned = raw.replace(":", "").replace(" ", "").lowercase()
        return if (cleaned.length == 64 && cleaned.all { it in '0'..'9' || it in 'a'..'f' }) cleaned else null
    }

    /** SHA-256 DER-кодировки сертификата в hex нижнего регистра. */
    fun fingerprint(certificate: X509Certificate): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.encoded))

    /** true, если отпечаток сертификата совпадает с ожидаемым. */
    fun matches(certificate: X509Certificate, expectedNormalized: String): Boolean =
        fingerprint(certificate) == expectedNormalized
}
