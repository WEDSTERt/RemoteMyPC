package ru.pult.pc.net;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import ru.pult.pc.launchers.AppLauncher;
import ru.pult.pc.launchers.IconExtractor;
import ru.pult.pc.pairing.PairingSession;
import ru.pult.pc.security.AuthLimiter;
import ru.pult.pc.security.DeviceToken;
import ru.pult.pc.storage.AppRegistry;
import ru.pult.pc.storage.DeviceStore;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import com.sun.jna.platform.win32.WinDef.HWND;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Маршрутизация команд протокола с состоянием (docs/protocol.md, раздел 4).
 * Этап 2: pair, auth. Этап 3: apps.list, apps.icon, app.launch, app.close.
 * Остальные команды — UNKNOWN_TYPE до своих этапов.
 */
public final class PultRouter {

    private final ObjectMapper mapper;
    private final DeviceStore devices;
    private final PairingSession pairing;
    private final AuthLimiter limiter;
    private final String serverName;
    private final Supplier<ObjectNode> addresses;
    private final AppRegistry apps;
    private final AppLauncher launcher;
    private final WindowController windows;
    private final ru.pult.pc.scripts.ScriptStore scripts;
    private final ru.pult.pc.scripts.ScriptRunner runner;
    private final ru.pult.pc.scripts.WindowLauncher scriptLauncher;

    public PultRouter(ObjectMapper mapper, DeviceStore devices, PairingSession pairing,
                      AuthLimiter limiter, String serverName, Supplier<ObjectNode> addresses,
                      AppRegistry apps, AppLauncher launcher, WindowController windows,
                      ru.pult.pc.scripts.ScriptStore scripts, ru.pult.pc.scripts.ScriptRunner runner,
                      ru.pult.pc.scripts.WindowLauncher scriptLauncher) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.devices = Objects.requireNonNull(devices, "devices");
        this.pairing = Objects.requireNonNull(pairing, "pairing");
        this.limiter = Objects.requireNonNull(limiter, "limiter");
        this.serverName = Objects.requireNonNull(serverName, "serverName");
        this.addresses = Objects.requireNonNull(addresses, "addresses");
        this.apps = Objects.requireNonNull(apps, "apps");
        this.launcher = Objects.requireNonNull(launcher, "launcher");
        this.windows = Objects.requireNonNull(windows, "windows");
        this.scripts = Objects.requireNonNull(scripts, "scripts");
        this.runner = Objects.requireNonNull(runner, "runner");
        this.scriptLauncher = Objects.requireNonNull(scriptLauncher, "scriptLauncher");
    }

    /**
     * Ответ на входящий конверт. Не бросает исключений наружу.
     * Без авторизованной сессии допускаются только pair и auth (раздел 4.2).
     */
    public Envelope route(Envelope request, Session session) {
        try {
            if (!session.isAuthorized() && !"pair".equals(request.type()) && !"auth".equals(request.type())) {
                return Envelope.error(request.requestId(), ErrorCode.UNAUTHORIZED,
                        "Сначала выполните auth", mapper);
            }
            return switch (request.type()) {
                case "pair" -> handlePair(request);
                case "auth" -> handleAuth(request, session);
                case "apps.list" -> handleAppsList(request);
                case "apps.icon" -> handleAppsIcon(request);
                case "app.launch" -> handleAppLaunch(request);
                case "app.close" -> handleAppClose(request);
                case "tray.list" -> handleTrayList(request);
                case "windows.list" -> handleWindowsList(request);
                case "window.restore" -> handleWindowRestore(request);
                case "window.close" -> handleWindowClose(request);
                case "window.stop" -> handleWindowStop(request);
                case "scripts.list" -> handleScriptsList(request);
                case "script.run" -> handleScriptRun(request);
                case "script.status" -> handleScriptStatus(request);
                case "script.stop" -> handleScriptStop(request);
                case "combos.list" -> handleCombosList(request);
                case "combo.run" -> handleComboRun(request);
                case "combo.stop" -> handleComboStop(request);
                default -> Envelope.error(request.requestId(), ErrorCode.UNKNOWN_TYPE,
                        "Команда не поддерживается: " + request.type(), mapper);
            };
        } catch (IOException e) {
            return Envelope.error(request.requestId(), ErrorCode.INTERNAL,
                    "Не удалось сохранить данные", mapper);
        }
    }

    /** pair: одноразовый код из QR, выдача токена, сохранение sha256(token). */
    Envelope handlePair(Envelope request) throws IOException {
        ObjectNode p = (ObjectNode) request.payload();
        String code = textOrNull(p, "pairingCode");
        String deviceId = textOrNull(p, "deviceId");
        String deviceName = textOrNull(p, "deviceName");
        String protocolVersion = textOrNull(p, "protocolVersion");
        String clientVersion = textOrNull(p, "clientVersion");
        if (code == null || deviceId == null || deviceName == null
                || protocolVersion == null || clientVersion == null) {
            return badRequest(request, "Отсутствуют обязательные поля pair");
        }
        ProtocolVersion clientVer;
        try {
            clientVer = ProtocolVersion.parse(protocolVersion);
        } catch (IllegalArgumentException e) {
            return badRequest(request, e.getMessage());
        }
        if (!clientVer.compatibleWith(ProtocolVersion.CURRENT)) {
            return mismatch(request);
        }

        if (!pairing.isActive()) {
            return pairingDisabled(request);
        }
        PairingSession.Outcome outcome = pairing.attempt(code);
        switch (outcome) {
            case DISABLED, EXPIRED -> {
                return pairingDisabled(request);
            }
            case INVALID_CODE -> {
                return Envelope.error(request.requestId(), ErrorCode.PAIRING_CODE_INVALID,
                        "Неверный код сопряжения", mapper);
            }
            case OK -> { /* продолжаем */ }
        }

        String token = DeviceToken.generate();
        devices.put(new DeviceStore.Device(
                deviceId, deviceName, DeviceToken.hash(token),
                clientVer.toString(), Instant.now(), false));

        ObjectNode result = mapper.createObjectNode();
        result.put("token", token);
        result.put("serverName", serverName);
        result.put("protocolVersion", ProtocolVersion.CURRENT.toString());
        result.put("clientVersion", ServerInfo.APP_VERSION);
        result.set("addresses", addresses.get());
        return Envelope.result(request.requestId(), result);
    }

    /** auth: проверка версии, токена, отзыва и блокировки. */
    Envelope handleAuth(Envelope request, Session session) {
        ObjectNode p = (ObjectNode) request.payload();
        String deviceId = textOrNull(p, "deviceId");
        String token = textOrNull(p, "token");
        String protocolVersion = textOrNull(p, "protocolVersion");
        String clientVersion = textOrNull(p, "clientVersion");
        if (deviceId == null || token == null || protocolVersion == null || clientVersion == null) {
            return badRequest(request, "Отсутствуют обязательные поля auth");
        }
        ProtocolVersion clientVer;
        try {
            clientVer = ProtocolVersion.parse(protocolVersion);
        } catch (IllegalArgumentException e) {
            return badRequest(request, e.getMessage());
        }
        if (!clientVer.compatibleWith(ProtocolVersion.CURRENT)) {
            return mismatch(request);
        }

        if (limiter.isLocked(deviceId)) {
            return Envelope.error(request.requestId(), ErrorCode.AUTH_LOCKED,
                    "Слишком много неудачных попыток. Подождите 60 секунд", mapper);
        }

        var device = devices.find(deviceId);
        if (device.isEmpty() || !DeviceToken.matches(token, device.get().tokenHash())) {
            limiter.recordFailure(deviceId);
            return Envelope.error(request.requestId(), ErrorCode.UNAUTHORIZED,
                    "Токен не подходит или устройство не сопряжено", mapper);
        }
        if (device.get().revoked()) {
            return Envelope.error(request.requestId(), ErrorCode.DEVICE_REVOKED,
                    "Устройство отозвано на ПК", mapper);
        }

        limiter.recordSuccess(deviceId);
        session.authorize(deviceId);
        ObjectNode result = mapper.createObjectNode();
        result.put("serverName", serverName);
        result.put("protocolVersion", ProtocolVersion.CURRENT.toString());
        result.put("clientVersion", ServerInfo.APP_VERSION);
        result.set("addresses", addresses.get());
        return Envelope.result(request.requestId(), result);
    }

    /** apps.list: список без missing и без hidden (если не includeHidden). */
    Envelope handleAppsList(Envelope request) {
        boolean includeHidden = request.payload().path("includeHidden").asBoolean(false);
        ArrayNode list = mapper.createArrayNode();
        for (AppRegistry.App app : apps.visible(includeHidden)) {
            ObjectNode n = list.addObject();
            n.put("appId", app.appId());
            n.put("name", app.name());
            n.put("source", app.source());
            n.put("hidden", app.hidden());
            n.put("iconHash", IconExtractor.keyFor(app.exePath() == null ? null : java.nio.file.Path.of(app.exePath())));
            n.set("scriptIds", mapper.createArrayNode());
        }
        ObjectNode result = mapper.createObjectNode();
        result.put("revision", apps.revision());
        result.set("apps", list);
        return Envelope.result(request.requestId(), result);
    }

    /** apps.icon: PNG 128×128; если иконки нет — стандартная. */
    Envelope handleAppsIcon(Envelope request) throws IOException {
        String appId = textOrNull(request.payload(), "appId");
        if (appId == null) {
            return badRequest(request, "Отсутствует appId");
        }
        Optional<AppRegistry.App> app = apps.find(appId);
        if (app.isEmpty() || app.get().missing()) {
            return Envelope.error(request.requestId(), ErrorCode.APP_NOT_FOUND,
                    "Программа не найдена", mapper);
        }
        IconExtractor.Icon icon = app.get().exePath() == null
                ? IconExtractor.defaultIcon()
                : IconExtractor.fromExeCached(java.nio.file.Path.of(app.get().exePath()))
                        .orElseGet(IconExtractor::defaultIcon);
        ObjectNode result = mapper.createObjectNode();
        result.put("appId", appId);
        result.put("iconHash", icon.iconHash());
        result.put("mime", "image/png");
        result.put("data", icon.pngBase64());
        return Envelope.result(request.requestId(), result);
    }

    /** app.launch: если окно открыто — вывести вперёд, иначе запустить. */
    Envelope handleAppLaunch(Envelope request) {
        String appId = textOrNull(request.payload(), "appId");
        if (appId == null) {
            return badRequest(request, "Отсутствует appId");
        }
        Optional<AppRegistry.App> app = apps.find(appId);
        if (app.isEmpty() || app.get().missing()) {
            return Envelope.error(request.requestId(), ErrorCode.APP_NOT_FOUND,
                    "Программа не найдена", mapper);
        }
        ObjectNode result = mapper.createObjectNode();
        result.put("appId", appId);
        if (windows.focusIfRunning(app.get())) {
            result.put("state", "focused");
            return Envelope.result(request.requestId(), result);
        }
        // Программа в трее: главное окно скрыто, восстанавливаем его, а не запускаем второй экземпляр (версия 1.16).
        if (ru.pult.pc.launchers.WindowList.restoreFromTray(app.get().exePath())) {
            result.put("state", "restored");
            return Envelope.result(request.requestId(), result);
        }
        AppLauncher.Command command = launcher.commandFor(app.get());
        if (command == null) {
            return Envelope.error(request.requestId(), ErrorCode.APP_LAUNCH_FAILED,
                    "Не удалось определить способ запуска", mapper);
        }
        try {
            launcher.start(command);
        } catch (IOException e) {
            return Envelope.error(request.requestId(), ErrorCode.APP_LAUNCH_FAILED,
                    "Не удалось запустить программу", mapper);
        }
        // Окно появляется не сразу: ждём его и выводим вперёд поверх других окон и полноэкранных игр.
        windows.focusAfterLaunch(app.get());
        result.put("state", "started");
        return Envelope.result(request.requestId(), result);
    }

    /** app.close: WM_CLOSE всем окнам процесса, ожидание до 5 секунд. */
    Envelope handleAppClose(Envelope request) {
        String appId = textOrNull(request.payload(), "appId");
        if (appId == null) {
            return badRequest(request, "Отсутствует appId");
        }
        boolean force = request.payload().path("force").asBoolean(false);
        Optional<AppRegistry.App> app = apps.find(appId);
        if (app.isEmpty() || app.get().missing()) {
            return Envelope.error(request.requestId(), ErrorCode.APP_NOT_FOUND,
                    "Программа не найдена", mapper);
        }
        String state = windows.close(app.get(), force, 5, TimeUnit.SECONDS);
        ObjectNode result = mapper.createObjectNode();
        result.put("appId", appId);
        result.put("state", state);
        return Envelope.result(request.requestId(), result);
    }

    /** Все видимые окна с заголовком и процессом за один проход (быстрее, чем на каждую программу). */
    static List<ru.pult.pc.launchers.WindowList.Minimized> windowsWithProcess() {
        return ru.pult.pc.launchers.WindowList.visibleWindows();
    }

    /** tray.list: программы с запущенным процессом в трее (раздел 4.13). */
    Envelope handleTrayList(Envelope request) {
        // Протокол 4.13, версия 1.9: в оверлей попадают только программы БЕЗ открытого окна.
        List<ru.pult.pc.launchers.WindowList.Minimized> windowsByProcess = windowsWithProcess();
        ArrayNode list = mapper.createArrayNode();
        for (ru.pult.pc.launchers.TrayIcons.TrayProgram program : ru.pult.pc.launchers.TrayIcons.running()) {
            boolean hasWindow = windowsByProcess.stream()
                    .anyMatch(w -> w.process().equalsIgnoreCase(program.process()));
            if (hasWindow) {
                continue;
            }
            String appId = appIdFor(program);
            ObjectNode n = list.addObject();
            n.put("process", program.process());
            n.put("name", program.name());
            if (appId != null) {
                n.put("appId", appId);
            } else {
                n.putNull("appId");
            }
            n.put("hasWindow", false);
            n.putNull("windowId");
        }
        ObjectNode result = mapper.createObjectNode();
        result.set("programs", list);
        return Envelope.result(request.requestId(), result);
    }

    /**
     * appId программы трея. Если программы нет в реестре программ, она добавляется туда как manual:
     * так у каждой программы с определённым путём появляется appId, и кнопка «Запустить» работает.
     */
    private String appIdFor(ru.pult.pc.launchers.TrayIcons.TrayProgram program) {
        String existing = apps.visible(true).stream()
                .filter(a -> a.exePath() != null && a.exePath().equalsIgnoreCase(program.exePath()))
                .map(AppRegistry.App::appId)
                .findFirst()
                .orElse(null);
        if (existing != null) {
            return existing;
        }
        try {
            apps.sync(appsPlusTray(program));
            return apps.all().stream()
                    .filter(a -> a.exePath() != null && a.exePath().equalsIgnoreCase(program.exePath()))
                    .map(AppRegistry.App::appId)
                    .findFirst()
                    .orElse(null);
        } catch (java.io.IOException e) {
            return null;
        }
    }

    /** Текущие записи реестра плюс программа трея (для sync, который не должен удалить остальные). */
    private List<AppRegistry.Found> appsPlusTray(ru.pult.pc.launchers.TrayIcons.TrayProgram program) {
        List<AppRegistry.Found> found = new java.util.ArrayList<>();
        for (AppRegistry.App a : apps.all()) {
            if (!a.missing()) {
                found.add(new AppRegistry.Found(a.source(), a.key(), a.name(), a.exePath(), a.launchArg()));
            }
        }
        found.add(new AppRegistry.Found("manual", program.exePath(), program.name(), program.exePath(), null));
        return found;
    }
    /** Имена процессов, которые нельзя останавливать из Пульта (версия 1.11, window.stop). */
    static final java.util.Set<String> PROTECTED_PROCESSES = java.util.Set.of(
            "explorer", "dwm", "csrss", "winlogon", "services", "lsass", "svchost", "sihost",
            "shellexperiencehost", "searchhost", "startmenuexperiencehost", "java", "javaw");

    /** true, если процесс нельзя останавливать из Пульта. */
    static boolean isProtectedProcess(String process) {
        return process == null || process.isBlank() || PROTECTED_PROCESSES.contains(process.toLowerCase(java.util.Locale.ROOT));
    }

    /** window.stop: остановка программы, которой принадлежит окно (раздел 4.17, версия 1.11). */
    Envelope handleWindowStop(Envelope request) {
        ObjectNode p = (ObjectNode) request.payload();
        long windowId = p.path("windowId").asLong(0);
        String process = textOrNull(p, "process");
        String title = textOrNull(p, "title");
        var window = ru.pult.pc.launchers.WindowList.resolve(windowId, process, title);
        if (window.isEmpty()) {
            return Envelope.error(request.requestId(), ErrorCode.WINDOW_NOT_FOUND,
                    "Окно не найдено: возможно, программа уже закрыта", mapper);
        }
        String owner = ru.pult.pc.scripts.WindowTarget.processName(window.get());
        if (isProtectedProcess(owner)) {
            return badRequest(request, "Этот процесс нельзя остановить из Пульта: " + owner);
        }
        int pid = ru.pult.pc.launchers.WindowList.pidOf(window.get());
        if (!ru.pult.pc.launchers.WindowList.killProcessTree(pid)) {
            return Envelope.error(request.requestId(), ErrorCode.INTERNAL,
                    "Не удалось остановить программу " + owner, mapper);
        }
        ObjectNode result = mapper.createObjectNode();
        result.put("windowId", com.sun.jna.Pointer.nativeValue(window.get().getPointer()));
        result.put("process", owner);
        result.put("state", "stopped");
        return Envelope.result(request.requestId(), result);
    }
    /** windows.list: открытые окна, видимые и свёрнутые (раздел 4.14, версия 1.10). */
    /** Снимок открытых окон в формате windows.list (раздел 4.11). Общий для ответа и для windows.changed. */
    public ArrayNode windowsSnapshot() {
        ArrayNode list = mapper.createArrayNode();
        for (ru.pult.pc.launchers.WindowList.WindowInfo w : ru.pult.pc.launchers.WindowList.openWindows()) {
            ObjectNode n = list.addObject();
            n.put("windowId", w.windowId());
            n.put("title", w.title());
            n.put("process", w.process());
            n.put("minimized", w.minimized());
            String appId = appIdForWindow(w);
            if (appId != null) {
                n.put("appId", appId);
            } else {
                n.putNull("appId");
            }
        }
        return list;
    }

    Envelope handleWindowsList(Envelope request) {
        ArrayNode list = windowsSnapshot();
        ObjectNode result = mapper.createObjectNode();
        result.set("windows", list);
        return Envelope.result(request.requestId(), result);
    }

    /**
     * Процессы окон, которые не являются программами пользователя (версия 1.13): системные оболочки,
     * панели и оверлеи. Для их окон appId не назначается и программы не добавляются.
     */
    static final java.util.Set<String> SYSTEM_WINDOW_PROCESSES = java.util.Set.of(
            "explorer", "systemsettings", "textinputhost", "applicationframehost", "nvidia overlay",
            "shellexperiencehost", "searchhost", "startmenuexperiencehost", "lockapp", "sihost",
            "dwm", "csrss", "winlogon", "widgets", "gamebar", "textinputframe",
            "livecaptions", "narrator", "magnify", "osk");

    /** true, если окно принадлежит системному процессу, а не программе пользователя. */
    static boolean isSystemWindowProcess(String process) {
        return process == null || process.isBlank()
                || SYSTEM_WINDOW_PROCESSES.contains(process.toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * appId программы окна (версия 1.13): сопоставление по полному пути exe.
     * Программа без записи в реестре добавляется автоматически (source = window).
     * Системные окна и окна без доступного пути — null.
     */
    /**
     * Открытие программы для комбинации (версия 1.17, шаг launch): вывести вперёд, если открыта; иначе запустить.
     * Программа в трее — отдельный шаг tray.
     */
    public boolean openProgram(String appId) {
        Optional<AppRegistry.App> app = apps.find(appId);
        if (app.isEmpty() || app.get().missing()) {
            return false;
        }
        if (windows.focusIfRunning(app.get())) {
            return true;
        }
        AppLauncher.Command command = launcher.commandFor(app.get());
        if (command == null) {
            return false;
        }
        try {
            launcher.start(command);
        } catch (IOException e) {
            return false;
        }
        windows.focusAfterLaunch(app.get());
        return true;
    }

    private ru.pult.pc.combos.ComboStore comboStore;
    private ru.pult.pc.combos.ComboRunner comboRunner;

    /** Подключение комбинаций (версия 1.17): вызывается из Main после создания исполнителя. */
    public void attachCombos(ru.pult.pc.combos.ComboStore store, ru.pult.pc.combos.ComboRunner runner) {
        this.comboStore = store;
        this.comboRunner = runner;
    }

    /** combos.list: список комбинаций с количеством шагов (раздел 4.18). */
    Envelope handleCombosList(Envelope request) {
        if (comboStore == null) {
            return Envelope.error(request.requestId(), ErrorCode.INTERNAL, "Комбинации не подключены", mapper);
        }
        ArrayNode list = mapper.createArrayNode();
        try {
            for (ru.pult.pc.combos.Combo c : comboStore.all()) {
                ObjectNode n = list.addObject();
                n.put("comboId", c.comboId());
                n.put("name", c.name());
                n.put("stepsCount", c.steps().size());
            }
        } catch (IOException e) {
            return Envelope.error(request.requestId(), ErrorCode.INTERNAL, "Не удалось прочитать комбинации", mapper);
        }
        ObjectNode result = mapper.createObjectNode();
        result.set("combos", list);
        return Envelope.result(request.requestId(), result);
    }

    /** combo.run: запуск комбинации в фоне; ход приходит событиями combo.progress (раздел 4.19). */
    Envelope handleComboRun(Envelope request) {
        String comboId = textOrNull(request.payload(), "comboId");
        if (comboId == null) {
            return badRequest(request, "Отсутствует comboId");
        }
        if (comboStore == null || comboRunner == null) {
            return Envelope.error(request.requestId(), ErrorCode.INTERNAL, "Комбинации не подключены", mapper);
        }
        if (comboRunner.running() != null) {
            return badRequest(request, "Уже выполняется комбинация");
        }
        ru.pult.pc.combos.Combo combo;
        try {
            combo = comboStore.find(comboId).orElse(null);
        } catch (IOException e) {
            return Envelope.error(request.requestId(), ErrorCode.INTERNAL, "Не удалось прочитать комбинацию", mapper);
        }
        if (combo == null) {
            return badRequest(request, "Комбинация не найдена");
        }
        List<String> errors = combo.validate();
        if (!errors.isEmpty()) {
            return badRequest(request, errors.get(0));
        }
        ru.pult.pc.combos.Combo toRun = combo;
        Thread worker = new Thread(() -> {
            try {
                comboRunner.run(toRun);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "pult-combo-phone");
        worker.setDaemon(true);
        worker.start();
        ObjectNode result = mapper.createObjectNode();
        result.put("comboId", comboId);
        result.put("state", "started");
        return Envelope.result(request.requestId(), result);
    }

    /** combo.stop: текущий шаг завершается, следующие не выполняются. */
    Envelope handleComboStop(Envelope request) {
        if (comboRunner == null) {
            return Envelope.error(request.requestId(), ErrorCode.INTERNAL, "Комбинации не подключены", mapper);
        }
        boolean was = comboRunner.running() != null;
        comboRunner.stop();
        ObjectNode result = mapper.createObjectNode();
        result.put("state", was ? "stopping" : "idle");
        return Envelope.result(request.requestId(), result);
    }
    /** Программа по appId (для шагов комбинаций). */
    public Optional<AppRegistry.App> programOf(String appId) {
        return apps.find(appId);
    }

    /** Сценарий по идентификатору (для шагов комбинаций). */
    public ru.pult.pc.scripts.Script scriptOf(String scriptId) {
        return scripts.find(scriptId);
    }

    /** Исполнитель сценариев и связь с окнами программ (для шагов комбинаций). */
    public ru.pult.pc.scripts.ScriptRunner scriptRunner() {
        return runner;
    }

    public ru.pult.pc.scripts.WindowLauncher windowLauncher() {
        return scriptLauncher;
    }

    public HWND windowOfApp(String appId) {
        if (appId == null) return null;
        for (ru.pult.pc.launchers.WindowList.WindowInfo w : ru.pult.pc.launchers.WindowList.openWindows()) {
            if (w.minimized()) continue;
            if (appId.equals(appIdOfWindow(w.handle()))) {
                return w.handle();
            }
        }
        return null;
    }
    /** appId программы по дескриптору окна (версия 1.16, запись сценария). null — системное окно. */
    public String appIdOfWindow(com.sun.jna.platform.win32.WinDef.HWND hwnd) {
        String process = ru.pult.pc.scripts.WindowTarget.processName(hwnd);
        if (isSystemWindowProcess(process)) {
            return null;
        }
        return appIdForWindow(new ru.pult.pc.launchers.WindowList.WindowInfo(hwnd, process,
                ru.pult.pc.scripts.WindowTarget.windowText(hwnd), false));
    }
    private String appIdForWindow(ru.pult.pc.launchers.WindowList.WindowInfo w) {
        if (isSystemWindowProcess(w.process())) {
            return null;
        }
        String exe = ru.pult.pc.scripts.WindowTarget.exePathOf(w.handle());
        if (exe == null || exe.isBlank()) {
            return null;
        }
        // Store-приложение: сначала существующая Store-запись того же пакета (версия 1.13).
        Optional<String> storePackage = storePackageName(exe);
        if (storePackage.isPresent()) {
            Optional<AppRegistry.App> storeEntry = apps.all().stream()
                    .filter(a -> "store".equals(a.source()) && a.key() != null
                            && packageOfKey(a.key()).equalsIgnoreCase(storePackage.get()))
                    .findFirst();
            if (storeEntry.isPresent()) {
                return storeEntry.get().appId();
            }
        }
        // Несколько записей с тем же exe: детерминированно предпочитаем запись окна (source window),
        // иначе результат зависел бы от порядка записей и от того, что уже помечено в реестре (версия 1.16).
        Optional<AppRegistry.App> known = apps.all().stream()
                .filter(a -> a.exePath() != null && a.exePath().equalsIgnoreCase(exe))
                .sorted(java.util.Comparator.comparing((AppRegistry.App a) -> !"window".equals(a.source())))
                .findFirst();
        if (known.isPresent()) {
            return known.get().appId();
        }
        try {
            List<AppRegistry.Found> found = new java.util.ArrayList<>();
            for (AppRegistry.App a : apps.all()) {
                if (!a.missing()) {
                    found.add(new AppRegistry.Found(a.source(), a.key(), a.name(), a.exePath(), a.launchArg()));
                }
            }
            String fileName = exe.substring(exe.lastIndexOf('\\') + 1);
            String name = fileName.endsWith(".exe") ? fileName.substring(0, fileName.length() - 4) : fileName;
            found.add(new AppRegistry.Found("window", exe, name, exe, null));
            apps.sync(found);
            return apps.all().stream()
                    .filter(a -> a.exePath() != null && a.exePath().equalsIgnoreCase(exe))
                    .map(AppRegistry.App::appId)
                    .findFirst()
                    .orElse(null);
        } catch (java.io.IOException e) {
            return null;
        }
    }
    /**
     * Имя Store-пакета из пути exe: `...\WindowsApps\Microsoft.WindowsNotepad_11.2609.0_x64__8wekyb3d8bbwe\...`
     * → `Microsoft.WindowsNotepad`. Пусто, если путь не из WindowsApps.
     */
    static Optional<String> storePackageName(String exe) {
        String marker = "\\WindowsApps\\";
        int at = exe.toLowerCase(java.util.Locale.ROOT).indexOf(marker.toLowerCase(java.util.Locale.ROOT));
        if (at < 0) {
            return Optional.empty();
        }
        String rest = exe.substring(at + marker.length());
        int end = rest.indexOf('\\');
        String folder = end < 0 ? rest : rest.substring(0, end);
        int underscore = folder.indexOf('_');
        String name = underscore < 0 ? folder : folder.substring(0, underscore);
        return name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    /**
     * Имя пакета из key Store-записи: `Microsoft.WindowsNotepad_8wekyb3d8bbwe!App` → `Microsoft.WindowsNotepad`.
     */
    static String packageOfKey(String key) {
        int underscore = key.indexOf('_');
        return underscore < 0 ? key : key.substring(0, underscore);
    }
    /** window.close: закрытие окна через WM_CLOSE (раздел 4.15). */
    Envelope handleWindowClose(Envelope request) {
        ObjectNode p = (ObjectNode) request.payload();
        long windowId = p.path("windowId").asLong(0);
        String process = textOrNull(p, "process");
        String title = textOrNull(p, "title");
        var window = ru.pult.pc.launchers.WindowList.resolve(windowId, process, title);
        if (window.isEmpty()) {
            return Envelope.error(request.requestId(), ErrorCode.WINDOW_NOT_FOUND,
                    "Окно не найдено: возможно, оно уже закрыто", mapper);
        }
        ru.pult.pc.launchers.WindowList.requestClose(window.get());
        // Ждём закрытия окна до 2 секунд (версия 1.11): иначе экран телефона обновится раньше.
        boolean closed = ru.pult.pc.launchers.WindowList.waitGone(window.get(), 2000);
        ObjectNode result = mapper.createObjectNode();
        result.put("windowId", com.sun.jna.Pointer.nativeValue(window.get().getPointer()));
        result.put("state", closed ? "closed" : "close_requested");
        return Envelope.result(request.requestId(), result);
    }
    /**
     * window.restore: восстановление окна из оверлея (раздел 4.12). Дескриптор может устареть,
     * поэтому окно перепроверяется по процессу и заголовку.
     */
    Envelope handleWindowRestore(Envelope request) {
        ObjectNode p = (ObjectNode) request.payload();
        long windowId = p.path("windowId").asLong(0);
        String process = textOrNull(p, "process");
        String title = textOrNull(p, "title");
        var window = ru.pult.pc.launchers.WindowList.resolve(windowId, process, title);
        if (window.isEmpty()) {
            return Envelope.error(request.requestId(), ErrorCode.WINDOW_NOT_FOUND,
                    "Окно не найдено: возможно, оно уже закрыто", mapper);
        }
        boolean active = ru.pult.pc.launchers.WindowList.restore(window.get());
        ObjectNode result = mapper.createObjectNode();
        result.put("windowId", com.sun.jna.Pointer.nativeValue(window.get().getPointer()));
        if (!active) {
            return Envelope.error(request.requestId(), ErrorCode.WINDOW_NOT_ACTIVE,
                    "Окно восстановлено, но не стало активным", mapper);
        }
        result.put("state", "focused");
        return Envelope.result(request.requestId(), result);
    }
    /** scripts.list: метаданные сценариев (раздел 4.7), шаги не передаются. */
    Envelope handleScriptsList(Envelope request) {
        String appId = textOrNull(request.payload(), "appId");
        ArrayNode list = mapper.createArrayNode();
        for (ru.pult.pc.scripts.Script s : scripts.all(appId)) {
            ObjectNode n = list.addObject();
            n.put("scriptId", s.scriptId());
            n.put("appId", s.appId());
            n.put("name", s.name());
            n.put("stepsCount", s.steps().size());
        }
        ObjectNode result = mapper.createObjectNode();
        result.set("scripts", list);
        return Envelope.result(request.requestId(), result);
    }

    /** script.run: запуск сценария; одновременно выполняется только один (раздел 4.8). */
    Envelope handleScriptRun(Envelope request) {
        String scriptId = textOrNull(request.payload(), "scriptId");
        if (scriptId == null) {
            return badRequest(request, "Отсутствует scriptId");
        }
        ru.pult.pc.scripts.Script script = scripts.find(scriptId);
        if (script == null) {
            return Envelope.error(request.requestId(), ErrorCode.SCRIPT_NOT_FOUND,
                    "Сценарий не найден", mapper);
        }
        if (runner.status() != null) {
            return Envelope.error(request.requestId(), ErrorCode.SCRIPT_ALREADY_RUNNING,
                    "Уже выполняется другой сценарий", mapper);
        }
        // windowId (версия 1.14): окно, из которого запущен сценарий. Если оно уже закрыто — ошибка.
        long windowId = request.payload().path("windowId").asLong(0);
        HWND startWindow = null;
        if (windowId != 0) {
            var found = ru.pult.pc.launchers.WindowList.openWindows().stream()
                    .filter(w -> w.windowId() == windowId)
                    .findFirst();
            if (found.isPresent()) {
                startWindow = found.get().handle();
            } else {
                // Дескриптор окна изменился (игра пересоздала окно): берём текущее окно программы сценария.
                startWindow = windowOfApp(script.appId());
                if (startWindow == null) {
                    return Envelope.error(request.requestId(), ErrorCode.WINDOW_NOT_FOUND,
                            "Окно, из которого запущен сценарий, уже закрыто", mapper);
                }
                java.util.logging.Logger.getLogger(PultRouter.class.getName()).info("Окно " + windowId + " не найдено, сценарий выполняется в текущем окне программы");
            }
        }
        // Перед выполнением окно, из которого вызван сценарий, выводится вперёд (версия 1.16).
        if (startWindow != null) {
            ru.pult.pc.launchers.WindowList.restore(startWindow);
        }
        java.util.Optional<String> runId = runner.start(script, scriptLauncher, startWindow);
        if (runId.isEmpty()) {
            return Envelope.error(request.requestId(), ErrorCode.SCRIPT_ALREADY_RUNNING,
                    "Уже выполняется другой сценарий", mapper);
        }
        ObjectNode result = mapper.createObjectNode();
        result.put("scriptId", scriptId);
        result.put("runId", runId.get());
        return Envelope.result(request.requestId(), result);
    }

    /** script.status: состояние текущего выполнения или итог последнего (раздел 4.9). */
    Envelope handleScriptStatus(Envelope request) {
        String runId = textOrNull(request.payload(), "runId");
        ru.pult.pc.scripts.ScriptRunner.Status current = runner.status();
        ObjectNode result = mapper.createObjectNode();
        if (current != null && (runId == null || runId.equals(current.runId()))) {
            result.put("active", true);
            result.put("runId", current.runId());
            result.put("scriptId", current.scriptId());
            result.put("state", current.state());
            result.put("stepIndex", current.stepIndex());
            result.put("stepsTotal", current.stepsTotal());
            result.put("startedAt", current.startedAt() / 1000);
            return Envelope.result(request.requestId(), result);
        }
        ru.pult.pc.scripts.ScriptRunner.Result last = runner.lastResult();
        if (last != null && (runId == null || runId.equals(last.runId()))) {
            result.put("active", false);
            result.set("lastRun", resultNode(last));
            return Envelope.result(request.requestId(), result);
        }
        if (runId != null) {
            return Envelope.error(request.requestId(), ErrorCode.SCRIPT_NOT_FOUND,
                    "Выполнение не найдено", mapper);
        }
        result.put("active", false);
        result.putNull("lastRun");
        return Envelope.result(request.requestId(), result);
    }

    /** script.stop: запрос остановки текущего выполнения (раздел 4.10). */
    Envelope handleScriptStop(Envelope request) {
        String runId = textOrNull(request.payload(), "runId");
        if (runId == null) {
            return badRequest(request, "Отсутствует runId");
        }
        if (!runner.stop(runId)) {
            return Envelope.error(request.requestId(), ErrorCode.SCRIPT_NOT_FOUND,
                    "Выполнение не найдено", mapper);
        }
        ObjectNode result = mapper.createObjectNode();
        result.put("runId", runId);
        result.put("state", "stopping");
        return Envelope.result(request.requestId(), result);
    }

    /** Итог выполнения в формате script.finished (раздел 5.5). */
    ObjectNode resultNode(ru.pult.pc.scripts.ScriptRunner.Result r) {
        ObjectNode n = mapper.createObjectNode();
        n.put("runId", r.runId());
        n.put("scriptId", r.scriptId());
        n.put("status", r.status());
        n.put("durationMs", r.durationMs());
        if (r.errorCode() != null) {
            ObjectNode err = n.putObject("error");
            err.put("code", r.errorCode());
            err.put("message", r.errorMessage() == null ? "" : r.errorMessage());
            err.put("stepIndex", r.stepIndex());
        }
        return n;
    }
    private Envelope mismatch(Envelope request) {
        return Envelope.error(request.requestId(), ErrorCode.PROTOCOL_MISMATCH,
                "Несовместимая версия протокола. Сервер: " + ProtocolVersion.CURRENT, mapper);
    }

    private Envelope pairingDisabled(Envelope request) {
        return Envelope.error(request.requestId(), ErrorCode.PAIRING_DISABLED,
                "Режим сопряжения на ПК не включён", mapper);
    }

    private Envelope badRequest(Envelope request, String message) {
        return Envelope.error(request.requestId(), ErrorCode.BAD_REQUEST, message, mapper);
    }

    private static String textOrNull(com.fasterxml.jackson.databind.JsonNode p, String name) {
        var node = p.get(name);
        return node != null && node.isTextual() && !node.asText().isBlank() ? node.asText() : null;
    }
}
