package ru.pult.pc.scripts;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.pult.pc.net.Envelope;
import ru.pult.pc.net.PultRouter;
import ru.pult.pc.net.Session;
import ru.pult.pc.net.WindowController;
import ru.pult.pc.pairing.PairingSession;
import ru.pult.pc.security.AuthLimiter;
import ru.pult.pc.storage.AppRegistry;
import ru.pult.pc.storage.DeviceStore;
import ru.pult.pc.launchers.AppLauncher;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Команды сценариев: авторизация, список, запуск, статус, стоп (docs/protocol.md, раздел 4.7–4.10). */
class ScriptCommandsTest {

    @TempDir
    Path dir;

    private final ObjectMapper mapper = new ObjectMapper();

    private static final String SCRIPT = """
            {"scriptId":"hello","appId":"notepad","name":"Привет",
             "steps":[{"type":"wait_window","process":"notepad"},{"type":"text","value":"x"}]}
            """;

    private PultRouter router(ScriptStore store, ScriptRunner runner) throws Exception {
        Clock clock = Clock.systemUTC();
        return new PultRouter(mapper,
                new DeviceStore(dir.resolve("devices.json"), mapper),
                new PairingSession(clock), new AuthLimiter(clock), "PC",
                () -> mapper.createObjectNode(),
                new AppRegistry(dir.resolve("apps.json"), mapper),
                new AppLauncher(), new NoopWindows(),
                store, runner, new NoopLauncher());
    }

    private ScriptStore storeWithScript() throws Exception {
        Path scripts = dir.resolve("scripts");
        Files.createDirectories(scripts);
        Files.writeString(scripts.resolve("hello.json"), SCRIPT);
        return new ScriptStore(scripts, mapper);
    }

    @Test
    void scriptsListWithoutAuthIsUnauthorized() throws Exception {
        PultRouter r = router(storeWithScript(), new ScriptRunner(s -> { }));
        Envelope resp = r.route(new Envelope("scripts.list", "r", mapper.createObjectNode()), new Session());
        assertEquals("UNAUTHORIZED", resp.payload().get("code").asText());
    }

    @Test
    void scriptRunWithoutAuthIsUnauthorized() throws Exception {
        PultRouter r = router(storeWithScript(), new ScriptRunner(s -> { }));
        ObjectNode p = mapper.createObjectNode().put("scriptId", "hello");
        assertEquals("UNAUTHORIZED", r.route(new Envelope("script.run", "r", p), new Session())
                .payload().get("code").asText());
    }

    @Test
    void scriptsListReturnsMetadataWithoutSteps() throws Exception {
        PultRouter r = router(storeWithScript(), new ScriptRunner(s -> { }));
        Session authed = authorized(r);
        Envelope resp = r.route(new Envelope("scripts.list", "r", mapper.createObjectNode()), authed);
        assertEquals("result", resp.type());
        var first = resp.payload().get("scripts").get(0);
        assertEquals("hello", first.get("scriptId").asText());
        assertEquals(2, first.get("stepsCount").asInt());
        assertFalse(first.has("steps"), "шаги телефону не передаются");
    }

    @Test
    void unknownScriptIdIsNotFound() throws Exception {
        PultRouter r = router(storeWithScript(), new ScriptRunner(s -> { }));
        ObjectNode p = mapper.createObjectNode().put("scriptId", "нет-такого");
        assertEquals("SCRIPT_NOT_FOUND", r.route(new Envelope("script.run", "r", p), authorized(r))
                .payload().get("code").asText());
    }

    @Test
    void stopUnknownRunIdIsNotFound() throws Exception {
        PultRouter r = router(storeWithScript(), new ScriptRunner(s -> { }));
        ObjectNode p = mapper.createObjectNode().put("runId", "нет");
        assertEquals("SCRIPT_NOT_FOUND", r.route(new Envelope("script.stop", "r", p), authorized(r))
                .payload().get("code").asText());
    }

    @Test
    void statusWhenIdleReportsNotActive() throws Exception {
        PultRouter r = router(storeWithScript(), new ScriptRunner(s -> { }));
        Envelope resp = r.route(new Envelope("script.status", "r", mapper.createObjectNode()), authorized(r));
        assertFalse(resp.payload().get("active").asBoolean());
    }

    @Test
    void runStartsAndSecondRunIsRejected() throws Exception {
        ScriptRunner runner = new ScriptRunner(s -> { });
        PultRouter r = router(storeWithScript(), runner);
        Session session = authorized(r);
        ObjectNode p = mapper.createObjectNode().put("scriptId", "hello");
        Envelope first = r.route(new Envelope("script.run", "r1", p), session);
        assertEquals("result", first.type(), first.toJson(mapper));
        // Первый сценарий ждёт окно (его нет) и тянется до таймаута: второй запуск отклоняется сразу.
        Envelope second = r.route(new Envelope("script.run", "r2", p), session);
        assertEquals("SCRIPT_ALREADY_RUNNING", second.payload().get("code").asText());
        String runId = first.payload().get("runId").asText();
        runner.stop(runId);
        awaitIdle(runner);
    }

    /** Авторизованная сессия для команд сценариев. */
    private Session authorized(PultRouter r) {
        Session session = new Session();
        session.authorize("test-device");
        return session;
    }

    private static void awaitIdle(ScriptRunner runner) throws InterruptedException {
        long end = System.currentTimeMillis() + 15_000;
        while (runner.status() != null && System.currentTimeMillis() < end) {
            TimeUnit.MILLISECONDS.sleep(100);
        }
    }

    /** Окна не управляются в тесте. */
    static final class NoopWindows implements WindowController {
        @Override
        public boolean focusIfRunning(AppRegistry.App app) {
            return false;
        }

        @Override
        public void focusAfterLaunch(AppRegistry.App app) {
        }

        @Override
        public String close(AppRegistry.App app, boolean force, long timeout, TimeUnit unit) {
            return "not_running";
        }
    }

    /** Запуск программ не выполняется в тесте. */
    static final class NoopLauncher implements ru.pult.pc.scripts.WindowLauncher {
        @Override
        public void launch(String appId) {
        }

        @Override
        public void focus(String appId) {
        }
        @Override
        public com.sun.jna.platform.win32.WinDef.HWND currentWindow(String appId) {
            return null;
        }
    }
}
