package ru.pult.pc.net;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.DefaultSSLWebSocketServerFactory;
import org.java_websocket.server.WebSocketServer;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * WebSocket-сервер поверх TLS (docs/protocol.md, раздел 1).
 * Маршрутизация команд — в {@link PultRouter}.
 */
public final class PultServer extends WebSocketServer {

    private static final Logger LOG = Logger.getLogger(PultServer.class.getName());
    private static final int MAX_MESSAGE_BYTES = 2 * 1024 * 1024;

    private final ObjectMapper mapper;
    private final PultRouter router;
    private final Consumer<String> journal;
    private final java.util.Map<WebSocket, Session> sessions = new java.util.concurrent.ConcurrentHashMap<>();

    public PultServer(int port,
                      KeyStore keyStore,
                      char[] keyPass,
                      ObjectMapper mapper,
                      PultRouter router,
                      Consumer<String> journal) throws Exception {
        super(new InetSocketAddress(port));
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.router = Objects.requireNonNull(router, "router");
        this.journal = Objects.requireNonNull(journal, "journal");
        setReuseAddr(true);
        setConnectionLostTimeout(30);
        setWebSocketFactory(new DefaultSSLWebSocketServerFactory(buildSslContext(keyStore, keyPass)));
    }

    @Override
    public void onOpen(WebSocket conn, ClientHandshake handshake) {
        sessions.put(conn, new Session());
        journal.accept("Подключение: " + conn.getRemoteSocketAddress());
    }

    @Override
    public void onClose(WebSocket conn, int code, String reason, boolean remote) {
        sessions.remove(conn);
        journal.accept("Отключение: " + conn.getRemoteSocketAddress() + " (" + reason + ")");
    }

    @Override
    public void onMessage(WebSocket conn, String message) {
        if (message.getBytes(StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES) {
            conn.send(Envelope.error("", ErrorCode.BAD_REQUEST, "Сообщение слишком большое", mapper)
                    .toJson(mapper));
            return;
        }
        Envelope response;
        try {
            Session session = sessions.computeIfAbsent(conn, c -> new Session());
            Envelope request = Envelope.parse(mapper, message);
            response = router.route(request, session);
            // Журнал: какая команда пришла и каков результат (для диагностики, без токенов).
            journal.accept("Команда " + request.type() + " от " + conn.getRemoteSocketAddress()
                    + " -> " + response.type()
                    + (response.payload().has("code") ? " [" + response.payload().get("code").asText() + "]" : "")
                    + (response.payload().has("state") ? " state=" + response.payload().get("state").asText() : ""));
        } catch (Envelope.BadRequestException e) {
            response = Envelope.error("", ErrorCode.BAD_REQUEST, e.getMessage(), mapper);
        }
        // Соединение могло закрыться, пока команда выполнялась: тогда ответ отбрасываем, а не падаем.
        if (conn.isOpen()) {
            conn.send(response.toJson(mapper));
        }
    }

    /**
     * Рассылка события (script.progress, script.finished) всем авторизованным соединениям
     * (раздел 5). Событие не требует requestId от телефона: генерирует ПК.
     */
    public void broadcast(Envelope event) {
        String json = event.toJson(mapper);
        for (var entry : sessions.entrySet()) {
            if (entry.getValue().isAuthorized()) {
                entry.getKey().send(json);
            }
        }
    }
    @Override
    public void onError(WebSocket conn, Exception ex) {
        LOG.log(Level.WARNING, "Ошибка сервера", ex);
        journal.accept("Ошибка сервера: " + ex.getMessage());
    }

    @Override
    public void onStart() {
        journal.accept("Сервер запущен на порту " + getPort());
    }

    private static SSLContext buildSslContext(KeyStore keyStore, char[] keyPass) throws Exception {
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, keyPass);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);
        return ctx;
    }
}
