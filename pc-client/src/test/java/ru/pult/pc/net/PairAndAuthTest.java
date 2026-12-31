package ru.pult.pc.net;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.pult.pc.pairing.PairingSession;
import ru.pult.pc.security.AuthLimiter;
import ru.pult.pc.storage.AppRegistry;
import ru.pult.pc.storage.DeviceStore;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

/** Тесты команд pair и auth (docs/protocol.md, раздел 4.1 и 4.2). */
class PairAndAuthTest {

    @TempDir
    Path dir;

    private final ObjectMapper mapper = new ObjectMapper();
    private Instant now;
    private Clock clock;
    private PairingSession pairing;
    private AuthLimiter limiter;
    private DeviceStore devices;
    private PultRouter router;

    private static final String DEVICE = "b6f0c2d4-5e8a-4f10-9c3b-1a2b3c4d5e6f";
    private static final String CODE = "482915";

    @BeforeEach
    void setUp() throws Exception {
        now = Instant.parse("2026-12-30T12:00:00Z");
        clock = new MutableClock(() -> now);
        pairing = new PairingSession(clock);
        limiter = new AuthLimiter(clock);
        devices = new DeviceStore(dir.resolve("devices.json"), mapper);
        router = newRouter(devices);
    }

    private PultRouter newRouter(DeviceStore store) throws Exception {
        AppRegistry registry = new AppRegistry(dir.resolve("apps.json"), mapper);
        ru.pult.pc.scripts.ScriptStore scripts = new ru.pult.pc.scripts.ScriptStore(dir.resolve("scripts"), mapper);
        ru.pult.pc.scripts.ScriptRunner runner = new ru.pult.pc.scripts.ScriptRunner(s -> { });
        return new PultRouter(mapper, store, pairing, limiter, "DESKTOP-TEST",
                () -> ServerInfo.addresses(mapper, 8765, new TailscaleInfo(mapper)),
                registry, new ru.pult.pc.launchers.AppLauncher(), new NoopWindows(),
                scripts, runner, new ru.pult.pc.scripts.WindowLauncher() {
                    public void launch(String appId) { }
                    public void focus(String appId) { }
                    public com.sun.jna.platform.win32.WinDef.HWND currentWindow(String appId) { return null; }
                });
    }

    /** Контроллер окон без реального запуска: тесты pair/auth не трогают программы. */
    static final class NoopWindows implements WindowController {
        @Override
        public boolean focusIfRunning(ru.pult.pc.storage.AppRegistry.App app) {
            return false;
        }

        @Override
        public void focusAfterLaunch(ru.pult.pc.storage.AppRegistry.App app) {
        }

        @Override
        public String close(ru.pult.pc.storage.AppRegistry.App app, boolean force,
                            long timeout, java.util.concurrent.TimeUnit unit) {
            return "not_running";
        }
    }

    private Envelope pair(String code, String protocol) {
        ObjectNode p = mapper.createObjectNode();
        p.put("pairingCode", code);
        p.put("deviceId", DEVICE);
        p.put("deviceName", "Pixel 8");
        p.put("protocolVersion", protocol);
        p.put("clientVersion", "1.0.0");
        return router.route(new Envelope("pair", "req-pair", p), new Session());
    }

    private Envelope auth(String token, String protocol) {
        ObjectNode p = mapper.createObjectNode();
        p.put("deviceId", DEVICE);
        p.put("token", token);
        p.put("protocolVersion", protocol);
        p.put("clientVersion", "1.0.0");
        return router.route(new Envelope("auth", "req-auth", p), new Session());
    }

    private String pairAndGetToken() {
        pairing.enable(CODE);
        Envelope resp = pair(CODE, "1.3");
        assertEquals("result", resp.type(), resp.toJson(mapper));
        return resp.payload().get("token").asText();
    }

    private String errorCode(Envelope resp) {
        assertEquals("error", resp.type());
        return resp.payload().get("code").asText();
    }

    // ---- pair ----

    @Test
    void pairWithCorrectCodeReturnsTokenAndAddresses() {
        pairing.enable(CODE);
        Envelope resp = pair(CODE, "1.3");
        assertEquals("result", resp.type());
        String token = resp.payload().get("token").asText();
        assertTrue(token.length() >= 40, "токен — 32 байта в base64url");
        assertTrue(resp.payload().get("addresses").isObject());
        assertEquals(8765, resp.payload().get("addresses").get("port").asInt());
    }

    @Test
    void pairStoresOnlyHashOfToken() {
        String token = pairAndGetToken();
        DeviceStore.Device stored = devices.find(DEVICE).orElseThrow();
        assertNotEquals(token, stored.tokenHash(), "на ПК не должен храниться сам токен");
        assertEquals(64, stored.tokenHash().length());
    }

    @Test
    void pairWithWrongCodeIsRejected() {
        pairing.enable(CODE);
        assertEquals("PAIRING_CODE_INVALID", errorCode(pair("000000", "1.3")));
        assertTrue(devices.find(DEVICE).isEmpty());
    }

    @Test
    void pairWhenPairingDisabledIsRejected() {
        assertEquals("PAIRING_DISABLED", errorCode(pair(CODE, "1.3")));
    }

    @Test
    void pairWithExpiredCodeIsRejected() {
        pairing.enable(CODE);
        now = now.plus(Duration.ofMinutes(2).plusSeconds(1));
        assertEquals("PAIRING_DISABLED", errorCode(pair(CODE, "1.3")));
    }

    @Test
    void codeIsSingleUseAfterSuccess() {
        pairAndGetToken();
        assertEquals("PAIRING_DISABLED", errorCode(pair(CODE, "1.3")));
    }

    @Test
    void fiveWrongCodesDisablePairing() {
        pairing.enable(CODE);
        for (int i = 0; i < 5; i++) {
            pair("000000", "1.3");
        }
        assertEquals("PAIRING_DISABLED", errorCode(pair(CODE, "1.3")));
    }

    @Test
    void pairWithDifferentMajorIsProtocolMismatch() {
        pairing.enable(CODE);
        assertEquals("PROTOCOL_MISMATCH", errorCode(pair(CODE, "2.0")));
    }

    @Test
    void pairWithoutRequiredFieldsIsBadRequest() {
        pairing.enable(CODE);
        ObjectNode p = mapper.createObjectNode().put("pairingCode", CODE);
        assertEquals("BAD_REQUEST", errorCode(router.route(new Envelope("pair", "r", p), new Session())));
    }

    // ---- auth ----

    @Test
    void authWithCorrectTokenSucceeds() {
        String token = pairAndGetToken();
        Envelope resp = auth(token, "1.3");
        assertEquals("result", resp.type(), resp.toJson(mapper));
        assertEquals("DESKTOP-TEST", resp.payload().get("serverName").asText());
    }

    @Test
    void authWithWrongTokenIsUnauthorized() {
        pairAndGetToken();
        assertEquals("UNAUTHORIZED", errorCode(auth("неверный-токен", "1.3")));
    }

    @Test
    void authForUnknownDeviceIsUnauthorized() {
        assertEquals("UNAUTHORIZED", errorCode(auth("любой", "1.3")));
    }

    @Test
    void authWithoutTokenIsBadRequest() {
        ObjectNode p = mapper.createObjectNode()
                .put("deviceId", DEVICE).put("protocolVersion", "1.3").put("clientVersion", "1.0.0");
        assertEquals("BAD_REQUEST", errorCode(router.route(new Envelope("auth", "r", p), new Session())));
    }

    @Test
    void fiveFailedAuthsLockDeviceFor60Seconds() {
        String token = pairAndGetToken();
        for (int i = 0; i < 5; i++) {
            auth("плохой", "1.3");
        }
        assertEquals("AUTH_LOCKED", errorCode(auth(token, "1.3")), "даже верный токен заблокирован");
        now = now.plusSeconds(61);
        assertEquals("result", auth(token, "1.3").type(), "после 60 секунд доступ возвращается");
    }

    @Test
    void successfulAuthResetsFailureCounter() {
        String token = pairAndGetToken();
        for (int i = 0; i < 4; i++) {
            auth("плохой", "1.3");
        }
        assertEquals("result", auth(token, "1.3").type());
        for (int i = 0; i < 4; i++) {
            auth("плохой", "1.3");
        }
        assertEquals("result", auth(token, "1.3").type(), "счётчик сбросился после успеха");
    }

    @Test
    void revokedDeviceGetsDeviceRevoked() throws Exception {
        String token = pairAndGetToken();
        devices.revoke(DEVICE);
        assertEquals("DEVICE_REVOKED", errorCode(auth(token, "1.3")));
    }

    @Test
    void authWithDifferentMajorIsProtocolMismatch() {
        String token = pairAndGetToken();
        assertEquals("PROTOCOL_MISMATCH", errorCode(auth(token, "2.0")));
    }

    @Test
    void authSurvivesRestartOfDeviceStore() throws Exception {
        String token = pairAndGetToken();
        DeviceStore reloaded = new DeviceStore(dir.resolve("devices.json"), mapper);
        PultRouter afterRestart = newRouter(reloaded);
        ObjectNode p = mapper.createObjectNode()
                .put("deviceId", DEVICE).put("token", token)
                .put("protocolVersion", "1.3").put("clientVersion", "1.0.0");
        assertEquals("result", afterRestart.route(new Envelope("auth", "r", p), new Session()).type(),
                "сопряжение должно пережить перезапуск");
    }

    @Test
    void appsListWithoutAuthIsUnauthorized() {
        Envelope resp = router.route(new Envelope("apps.list", "r", mapper.createObjectNode()), new Session());
        assertEquals("UNAUTHORIZED", errorCode(resp));
    }

    @Test
    void appLaunchWithoutAuthIsUnauthorized() {
        ObjectNode p = mapper.createObjectNode().put("appId", "x");
        assertEquals("UNAUTHORIZED", errorCode(router.route(new Envelope("app.launch", "r", p), new Session())));
    }

    @Test
    void appsListWithAuthedSessionWorks() {
        String token = pairAndGetToken();
        Session session = new Session();
        ObjectNode p = mapper.createObjectNode().put("deviceId", DEVICE).put("token", token)
                .put("protocolVersion", "1.3").put("clientVersion", "1.0.0");
        assertEquals("result", router.route(new Envelope("auth", "a", p), session).type());
        Envelope list = router.route(new Envelope("apps.list", "l", mapper.createObjectNode()), session);
        assertEquals("result", list.type(), list.toJson(mapper));
        assertTrue(list.payload().has("revision"));
        assertTrue(list.payload().get("apps").isArray());
    }

    @Test
    void failedAuthDoesNotAuthorizeSession() {
        pairAndGetToken();
        Session session = new Session();
        ObjectNode p = mapper.createObjectNode().put("deviceId", DEVICE).put("token", "плохой")
                .put("protocolVersion", "1.3").put("clientVersion", "1.0.0");
        router.route(new Envelope("auth", "a", p), session);
        assertFalse(session.isAuthorized());
        assertEquals("UNAUTHORIZED", errorCode(router.route(
                new Envelope("apps.list", "l", mapper.createObjectNode()), session)));
    }
    @Test
    void unknownCommandIsUnknownTypeForAuthorizedSession() {
        String token = pairAndGetToken();
        Session session = new Session();
        ObjectNode p = mapper.createObjectNode().put("deviceId", DEVICE).put("token", token)
                .put("protocolVersion", "1.3").put("clientVersion", "1.0.0");
        router.route(new Envelope("auth", "a", p), session);
        assertEquals("UNKNOWN_TYPE", errorCode(router.route(
                new Envelope("scripts.run", "r", mapper.createObjectNode()), session)));
    }

    /** Часы, которые можно сдвигать в тесте. */
    static final class MutableClock extends Clock {
        private final java.util.function.Supplier<Instant> now;

        MutableClock(java.util.function.Supplier<Instant> now) {
            this.now = now;
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }
}
