package ru.pult.pc.net;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;
import java.net.Socket;
import java.net.URI;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Утилита проверки этапа 1 (не входит в продукт): подключается по wss:// с фиксацией
 * отпечатка сертификата, отправляет auth и печатает ответ сервера.
 * Доверие — только по отпечатку (docs/protocol.md, раздел 1); имя хоста не проверяется,
 * так как сертификат самоподписанный и привязан к отпечатку.
 */
public final class StageOneProbe {

    private StageOneProbe() {
    }

    public static void main(String[] args) throws Exception {
        String url = args.length > 0 ? args[0] : "wss://127.0.0.1:8765";
        String expected = args.length > 1 ? args[1] : null;
        ObjectMapper mapper = new ObjectMapper();

        CompletableFuture<String> reply = new CompletableFuture<>();
        WebSocketClient client = new WebSocketClient(new URI(url)) {
            @Override
            public void onOpen(ServerHandshake h) {
                send("{\"type\":\"auth\",\"requestId\":\"probe-1\",\"payload\":"
                        + "{\"deviceId\":\"probe\",\"protocolVersion\":\"1.3\",\"clientVersion\":\"1.0.0\"}}");
            }

            @Override
            public void onMessage(String message) {
                reply.complete(message);
            }

            @Override
            public void onClose(int code, String reason, boolean remote) {
                if (!reply.isDone()) {
                    reply.completeExceptionally(new IllegalStateException("Соединение закрыто: " + reason));
                }
            }

            @Override
            public void onError(Exception ex) {
                reply.completeExceptionally(ex);
            }
        };

        client.setSocketFactory(pinnedFactory(expected));
        client.connectBlocking(10, TimeUnit.SECONDS);
        System.out.println(mapper.readTree(reply.get(10, TimeUnit.SECONDS)).toPrettyString());
        client.close();
    }

    /**
     * Доверяет только сертификату с заданным SHA-256 отпечатком.
     * Проверка имени отключена: X509ExtendedTrustManager выполняет проверку
     * цепочки сам, поэтому JDK не требует SAN.
     */
    static SSLSocketFactory pinnedFactory(String expected) throws Exception {
        X509ExtendedTrustManager pinning = new X509ExtendedTrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) {
            }

            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {
            }

            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException {
                pin(chain);
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException {
                pin(chain);
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                pin(chain);
            }

            private void pin(X509Certificate[] chain) throws CertificateException {
                if (expected == null) {
                    return;
                }
                try {
                    String actual = HexFormat.of().formatHex(
                            MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded()));
                    if (!actual.equals(expected)) {
                        throw new CertificateException("Отпечаток не совпал: " + actual);
                    }
                } catch (CertificateException e) {
                    throw e;
                } catch (Exception e) {
                    throw new CertificateException(e);
                }
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, new TrustManager[]{pinning}, null);
        return ctx.getSocketFactory();
    }
}
