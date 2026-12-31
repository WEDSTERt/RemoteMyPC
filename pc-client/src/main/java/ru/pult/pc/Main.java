package ru.pult.pc;

import com.fasterxml.jackson.databind.ObjectMapper;
import ru.pult.pc.launchers.AppLauncher;
import ru.pult.pc.launchers.EpicScanner;
import ru.pult.pc.launchers.GogScanner;
import ru.pult.pc.launchers.SteamScanner;
import ru.pult.pc.launchers.UbisoftScanner;
import ru.pult.pc.launchers.PowerShellWindowController;
import ru.pult.pc.launchers.StartMenuScanner;
import ru.pult.pc.launchers.StoreAppsScanner;
import ru.pult.pc.net.Envelope;
import ru.pult.pc.net.PultRouter;
import ru.pult.pc.net.PultServer;
import ru.pult.pc.net.ServerInfo;
import ru.pult.pc.net.TailscaleInfo;
import ru.pult.pc.pairing.PairingQr;
import ru.pult.pc.pairing.PairingQrWindow;
import ru.pult.pc.pairing.PairingSession;
import ru.pult.pc.security.AuthLimiter;
import ru.pult.pc.security.CertificateStore;
import ru.pult.pc.security.KeystorePassword;
import ru.pult.pc.storage.AppRegistry;
import ru.pult.pc.storage.DeviceStore;
import ru.pult.pc.tray.TrayController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.CountDownLatch;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Точка входа клиента ПК «Пульт для ПК».
 * Этап 3: программы из меню «Пуск» и Microsoft Store, запуск и закрытие.
 */
public final class Main {

    private static final Logger LOG = Logger.getLogger(Main.class.getName());
    private static final int PORT = 8765;

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        ResourceBundle messages = ResourceBundle.getBundle("messages");
        Path dataDir = dataDirectory();
        Files.createDirectories(dataDir);

        char[] password = new KeystorePassword(dataDir).loadOrCreate();
        CertificateStore certStore = new CertificateStore(dataDir, password);
        KeyStore keyStore = certStore.loadOrCreate();
        String fingerprint = CertificateStore.fingerprint(keyStore.getCertificate("pult-server"));

        ObjectMapper mapper = new ObjectMapper();
        Clock clock = Clock.systemUTC();
        String computer = computerName();
        DeviceStore devices = new DeviceStore(dataDir.resolve("devices.json"), mapper);
        PairingSession pairing = new PairingSession(clock);
        AuthLimiter limiter = new AuthLimiter(clock);
        TailscaleInfo tailscale = new TailscaleInfo(mapper);
        AppRegistry apps = new AppRegistry(dataDir.resolve("apps.json"), mapper);

        AppLauncher appLauncher = new AppLauncher();
        PowerShellWindowController windowController = new PowerShellWindowController();
        ru.pult.pc.scripts.ScriptStore scripts = new ru.pult.pc.scripts.ScriptStore(dataDir.resolve("scripts"), mapper);
        ru.pult.pc.scripts.ScriptRunner runner = new ru.pult.pc.scripts.ScriptRunner(Main::journal);
        ru.pult.pc.scripts.WindowLauncher scriptLauncher = scriptLauncher(apps, appLauncher, windowController);

        PultRouter router = new PultRouter(mapper, devices, pairing, limiter, computer,
                () -> ServerInfo.addresses(mapper, PORT, tailscale),
                apps, appLauncher, windowController, scripts, runner, scriptLauncher);
        PultServer server = new PultServer(PORT, keyStore, password, mapper, router, Main::journal);
        server.start();
        // Запись сценария по горячей клавише Ctrl+F7 (версия 1.16).
        ru.pult.pc.net.RecordingOverlay overlay = new ru.pult.pc.net.RecordingOverlay();
        ru.pult.pc.net.RecordingController recording = new ru.pult.pc.net.RecordingController(
                scripts, router::appIdOfWindow, Main::journal,
                scriptId -> ru.pult.pc.scripts.ScriptEditorWindow.openScriptInBackground(mapper, scripts, apps, runner, scriptLauncher, scriptId),
                overlay);
        recording.startTracking();
        ru.pult.pc.net.RecordingHook recordingHook = new ru.pult.pc.net.RecordingHook(recording);
        recordingHook.start();
        journal("Запись сценария: Ctrl+F7 — начать и закончить");
        // Изменения открытых окон уходят всем авторизованным соединениям (раздел 5.6, версия 1.15).
        ru.pult.pc.net.WindowsMonitor windowsMonitor = new ru.pult.pc.net.WindowsMonitor(
                router::windowsSnapshot,
                snapshot -> server.broadcast(new Envelope("windows.changed", Envelope.newRequestId(),
                        mapper.createObjectNode().set("windows", snapshot))));
        windowsMonitor.start();        // Итог сценария уходит всем авторизованным соединениям (раздел 5.5).
        // Оверлей выполнения сценария: название и шаг, затем итог (версия 1.16).
        runner.onStep(s -> overlay.runStep(
                scripts.find(s.scriptId()) == null ? s.scriptId() : scripts.find(s.scriptId()).name(),
                s.stepIndex(), s.stepsTotal()));
        runner.onFinished(result -> {
            String name = scripts.find(result.scriptId()) == null ? result.scriptId() : scripts.find(result.scriptId()).name();
            String text = switch (result.status()) {
                case "success" -> "Выполнено: " + name;
                case "stopped" -> "Остановлено: " + name;
                default -> "Ошибка: " + name;
            };
            overlay.runFinished(text);
        });        runner.onFinished(result -> server.broadcast(new Envelope("script.finished", Envelope.newRequestId(),
                mapper.valueToTree(java.util.Map.of(
                        "runId", result.runId(),
                        "scriptId", result.scriptId(),
                        "status", result.status(),
                        "durationMs", result.durationMs())))));

        // Сканирование «Пуска» и Store в фоне: сервер не ждёт PowerShell.
        Thread scanner = new Thread(() -> refreshApps(apps, mapper), "pult-app-scan");
        scanner.setDaemon(true);
        scanner.start();

        PairingQr pairingQr = new PairingQr(mapper, clock);
        PairingQrWindow qrWindow = new PairingQrWindow(messages);
        Runnable enablePairing = () -> {
            String code = String.format("%06d", new SecureRandom().nextInt(1_000_000));
            pairing.enable(code);
            String host = ServerInfo.localIpv4().orElse(null);
            String tsHost = tailscale.dnsName().orElse(null);
            String uri = pairingQr.buildUri(host, tsHost, PORT, fingerprint, code, computer);
            qrWindow.show(uri, code);
            journal("Режим сопряжения включён на 2 минуты, адрес " + host + ":" + PORT
                    + (tsHost != null ? ", Tailscale " + tsHost : ""));
        };

        CountDownLatch shutdown = new CountDownLatch(1);
        // Комбинации (версия 1.17): хранилище в %APPDATA%\Pult\combos, исполнитель шагов через роутер.
        ru.pult.pc.combos.ComboStore comboStore = new ru.pult.pc.combos.ComboStore(dataDir.resolve("combos"), mapper);
        ru.pult.pc.combos.ComboRunner comboRunner = new ru.pult.pc.combos.ComboRunner(
                new ru.pult.pc.combos.ComboActionsImpl(router), Main::journal);
        router.attachCombos(comboStore, comboRunner);
        comboRunner.onProgress(p -> server.broadcast(new Envelope("combo.progress", Envelope.newRequestId(),
                mapper.valueToTree(java.util.Map.of("comboId", p.comboId(), "stepIndex", p.stepIndex(),
                        "stepsTotal", p.stepsTotal(), "stepType", p.stepType() == null ? "" : p.stepType(),
                        "status", p.status())))));
        TrayController tray = new TrayController(
                messages,
                () -> journal("Сервер работает, порт " + PORT + ", программ: " + apps.visible(false).size()),
                enablePairing,
                () -> chooseExeForGame(apps),
                () -> ru.pult.pc.scripts.ScriptEditorWindow.open(mapper, scripts, apps, runner, scriptLauncher),
                () -> ru.pult.pc.combos.ComboEditorWindow.open(comboStore, apps, scripts, comboRunner),
                shutdown::countDown);
        if (!tray.install()) {
            LOG.warning(messages.getString("error.tray.unsupported"));
        }
        tray.notify(messages.getString("app.title"),
                java.text.MessageFormat.format(messages.getString("tray.notify.started"), PORT));

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                server.stop(1000);
            } catch (Exception e) {
                LOG.log(Level.WARNING, "Ошибка остановки сервера", e);
            }
            tray.uninstall();
        }));

        shutdown.await();
        server.stop(1000);
        tray.uninstall();
    }

    /**
     * Сканирование «Пуска» и Store и синхронизация с реестром (раздел 9.6).
     * Ошибка одного источника не останавливает остальные.
     */
    static void refreshApps(AppRegistry apps, ObjectMapper mapper) {
        // Синхронизация выполняется только если ВСЕ источники отсканированы успешно.
        // Ошибка любого источника означает «не знаем», а не «программ нет» (раздел 9.6).
        List<AppRegistry.Found> found = new ArrayList<>();
        try {
            for (StartMenuScanner.Shortcut s : new StartMenuScanner(mapper).scan()) {
                found.add(new AppRegistry.Found("startmenu", s.target().toString(),
                        s.name(), s.target().toString(), s.arguments()));
            }
            for (StoreAppsScanner.StoreApp s : new StoreAppsScanner(mapper).scanOrThrow()) {
                found.add(new AppRegistry.Found("store", s.aumid(), s.name(), null, null));
            }
            for (SteamScanner.Game g : new SteamScanner(steamRoot()).scan()) {
                String exe = g.singleExe().map(Path::toString).orElse(null);
                found.add(new AppRegistry.Found("steam", String.valueOf(g.appId()), g.name(), exe, null));
            }
            for (EpicScanner.Game g : new EpicScanner(EpicScanner.defaultManifestsDir(), mapper).scan()) {
                String exe = g.exePath() == null ? null : g.exePath().toString();
                found.add(new AppRegistry.Found("epic", g.appName(), g.displayName(), exe, null));
            }
            for (UbisoftScanner.Game g : new UbisoftScanner().scan()) {
                found.add(new AppRegistry.Found("ubisoft", g.id(), g.name(), null, null));
            }
            for (GogScanner.Game g : new GogScanner().scan()) {
                found.add(new AppRegistry.Found("gog", g.gameId(), g.name(), g.exePath().toString(), null));
            }
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Сканирование программ не выполнено, реестр не изменён", e);
            return;
        }
        // Синхронизация видит ВСЁ найденное, чтобы пропажа не выводилась из отфильтрованного.
        // Деинсталляторы и дубликаты скрываются (hidden), а не удаляются (раздел 9.1a).
        java.util.Set<String> keptKeys = new java.util.HashSet<>();
        for (AppRegistry.Found f : ru.pult.pc.storage.ProgramFilter.dedupe(found,
                AppRegistry.Found::name, AppRegistry.Found::source)) {
            keptKeys.add(f.source() + "\u0000" + f.key());
        }
        try {
            if (apps.sync(found)) {
                journal("Список программ обновлён, ревизия " + apps.revision());
            }
            for (AppRegistry.App app : apps.all()) {
                boolean shouldHide = ru.pult.pc.storage.ProgramFilter.isExcluded(app.name(), app.exePath())
                        || (!app.missing() && !keptKeys.contains(app.source() + "\u0000" + app.key()));
                if (shouldHide != app.hidden()) {
                    apps.setHidden(app.appId(), shouldHide);
                }
            }
        } catch (java.io.IOException e) {
            LOG.log(Level.WARNING, "Не удалось сохранить список программ", e);
        }
    }
    /**
     * Выбор exe для игры Steam или Epic без exePath (раздел 9.3a).
     * Берёт первую такую программу; выбор сохраняется в реестре и не сбрасывается.
     */
    static void chooseExeForGame(AppRegistry apps) {
        var candidates = ru.pult.pc.launchers.ExeChooser.candidates(apps);
        if (candidates.isEmpty()) {
            journal("Нет игр без exe: выбор не требуется");
            return;
        }
        var app = candidates.get(0);
        ru.pult.pc.launchers.ExeChooser.choose(app).ifPresent(path -> {
            try {
                apps.chooseExe(app.appId(), path.toString());
                journal("exe для «" + app.name() + "» сохранён: " + path);
            } catch (java.io.IOException e) {
                LOG.log(Level.WARNING, "Не удалось сохранить выбор exe", e);
            }
        });
    }
    /**
     * Связка движка сценариев с управлением программами (этап 3): launch — запуск по appId,
     * focus — вывод окна вперёд. Логика та же, что у команд app.launch.
     */
    static ru.pult.pc.scripts.WindowLauncher scriptLauncher(AppRegistry apps, AppLauncher launcher,
                                                            PowerShellWindowController windows) {
        return new ru.pult.pc.scripts.WindowLauncher() {
            @Override
            public void launch(String appId) {
                apps.find(appId).ifPresent(app -> {
                    AppLauncher.Command command = launcher.commandFor(app);
                    if (command != null) {
                        try {
                            launcher.start(command);
                        } catch (java.io.IOException e) {
                            LOG.log(Level.WARNING, "Не удалось запустить " + appId, e);
                        }
                    }
                });
            }

            @Override
            public void focus(String appId) {
                apps.find(appId).ifPresent(windows::focusIfRunning);
            }

            @Override
            public com.sun.jna.platform.win32.WinDef.HWND currentWindow(String appId) {
                return apps.find(appId).map(app -> windows.windowHandle(app)).orElse(null);
            }
        };
    }
    /** Каталог установки Steam из реестра; по умолчанию стандартный путь. */
    static Path steamRoot() {
        String fromRegistry = ru.pult.pc.launchers.RegistryReader
                .value("HKLM\\SOFTWARE\\WOW6432Node\\Valve\\Steam", "InstallPath")
                .orElse(null);
        return Path.of(fromRegistry != null ? fromRegistry : "C:\\Program Files (x86)\\Steam");
    }
    /** Каталог данных пользователя: %APPDATA%\Pult (на Windows). */
    static Path dataDirectory() {
        String appData = System.getenv("APPDATA");
        if (appData == null || appData.isBlank()) {
            appData = System.getProperty("user.home");
        }
        return Path.of(appData, "Pult");
    }

    private static String computerName() {
        String name = System.getenv("COMPUTERNAME");
        return name != null && !name.isBlank() ? name : "PC";
    }

    static void journal(String message) {
        LOG.info(message);
    }
}
