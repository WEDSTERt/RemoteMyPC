package ru.pult.pc.launchers;

import com.sun.jna.platform.win32.User32;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.platform.win32.WinDef.HWND;
import ru.pult.pc.scripts.WindowTarget;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Свёрнутые окна — оверлей на телефоне (docs/protocol.md, раздел 4.11–4.12).
 * Окно считается свёрнутым, если оно видимо, имеет заголовок и IsIconic = true.
 */
public final class WindowList {

    /** Свёрнутое окно: дескриптор, процесс, заголовок. */
    public record Minimized(HWND handle, String process, String title) {
        /** Числовой дескриптор для протокола. */
        public long windowId() {
            return com.sun.jna.Pointer.nativeValue(handle.getPointer());
        }
    }

    /** IsIconic из user32: в JNA-platform отсутствует. */
    interface Iconic extends com.sun.jna.Library {
        Iconic INSTANCE = com.sun.jna.Native.load("user32", Iconic.class, com.sun.jna.win32.W32APIOptions.DEFAULT_OPTIONS);

        boolean IsIconic(HWND hwnd);
    }

    private WindowList() {
    }

    /** Ожидание исчезновения окна до timeoutMs. true, если окно закрылось. */
    public static boolean waitGone(HWND window, long timeoutMs) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            if (!User32.INSTANCE.IsWindow(window)) {
                return true;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return !User32.INSTANCE.IsWindow(window);
    }

    /** PID процесса, которому принадлежит окно. */
    public static int pidOf(HWND window) {
        IntByReference pid = new IntByReference();
        User32.INSTANCE.GetWindowThreadProcessId(window, pid);
        return pid.getValue();
    }

    /** Завершение процесса и его дочерних процессов (версия 1.11, window.stop). */
    public static boolean killProcessTree(int pid) {
        if (pid <= 0) {
            return false;
        }
        try {
            Process p = new ProcessBuilder("taskkill", "/PID", String.valueOf(pid), "/T", "/F")
                    .redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor(15, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }
    /** Видимые окна с признаком свёрнутости (версия 1.10: оверлей «Окна»). */
    public static List<WindowInfo> openWindows() {
        List<WindowInfo> result = new ArrayList<>();
        User32.INSTANCE.EnumWindows((hwnd, data) -> {
            if (User32.INSTANCE.IsWindowVisible(hwnd)) {
                String title = WindowTarget.windowText(hwnd);
                if (!title.isEmpty()) {
                    boolean minimized = Iconic.INSTANCE.IsIconic(hwnd);
                    result.add(new WindowInfo(hwnd, WindowTarget.processName(hwnd), title, minimized));
                }
            }
            return true;
        }, null);
        return result;
    }

    /**
     * Открытие программы из трея (версия 1.16): у программы, свёрнутой в трей, главного окна нет в списке видимых,
     * но окно с заголовком существует. Ищем такие окна процесса по пути exe, восстанавливаем и выводим вперёд.
     * true, если окно найдено и восстановлено; false, если окон нет (тогда программу нужно запустить).
     */
    public static boolean restoreFromTray(String exePath) {
        if (exePath == null || exePath.isBlank()) {
            return false;
        }
        List<HWND> found = new ArrayList<>();
        User32.INSTANCE.EnumWindows((hwnd, data) -> {
            if (!WindowTarget.windowText(hwnd).isEmpty()) {
                String exe = WindowTarget.exePathOf(hwnd);
                if (exe != null && exe.equalsIgnoreCase(exePath)) {
                    found.add(hwnd);
                }
            }
            return true;
        }, null);
        if (found.isEmpty()) {
            return false;
        }
        HWND target = found.get(0);
        User32.INSTANCE.ShowWindow(target, 9); // SW_RESTORE: показать скрытое и развернуть свёрнутое
        // Окно найдено и восстановлено: запуск второго экземпляра не нужен, даже если фокус не отдан (версия 1.16).
        restore(target);
        return true;
    }
    /** Окно с признаком свёрнутости. */
    public record WindowInfo(HWND handle, String process, String title, boolean minimized) {
        public long windowId() {
            return com.sun.jna.Pointer.nativeValue(handle.getPointer());
        }
    }

    /**
     * Закрытие окна: WM_CLOSE главному окну (PostMessage, без ожидания). Программа сама решает,
     * спрашивать ли о сохранении. true, если сообщение отправлено.
     */
    public static boolean requestClose(HWND window) {
        final int WM_CLOSE = 0x0010;
        User32.INSTANCE.PostMessage(window, WM_CLOSE, null, null);
        return true;
    }
    /** Все видимые окна с заголовком и процессом за один проход по окнам системы. */
    public static List<Minimized> visibleWindows() {
        List<Minimized> result = new ArrayList<>();
        User32.INSTANCE.EnumWindows((hwnd, data) -> {
            if (User32.INSTANCE.IsWindowVisible(hwnd)) {
                String title = WindowTarget.windowText(hwnd);
                if (!title.isEmpty()) {
                    result.add(new Minimized(hwnd, WindowTarget.processName(hwnd), title));
                }
            }
            return true;
        }, null);
        return result;
    }
    /** Все свёрнутые окна с заголовком. */
    public static List<Minimized> minimized() {
        List<Minimized> result = new ArrayList<>();
        User32.INSTANCE.EnumWindows((hwnd, data) -> {
            if (User32.INSTANCE.IsWindowVisible(hwnd) && Iconic.INSTANCE.IsIconic(hwnd)) {
                String title = WindowTarget.windowText(hwnd);
                if (!title.isEmpty()) {
                    result.add(new Minimized(hwnd, WindowTarget.processName(hwnd), title));
                }
            }
            return true;
        }, null);
        return result;
    }

    /**
     * Окно для восстановления: сначала по дескриптору, если он ещё существует и процесс совпадает;
     * иначе — по процессу и заголовку (дескриптор мог устареть при пересоздании окна).
     */
    public static Optional<HWND> resolve(long windowId, String process, String title) {
        if (windowId != 0) {
            HWND byId = new HWND(new com.sun.jna.Pointer(windowId));
            if (User32.INSTANCE.IsWindow(byId) && process != null
                    && process.equalsIgnoreCase(WindowTarget.processName(byId))) {
                return Optional.of(byId);
            }
        }
        for (Minimized w : minimized()) {
            boolean sameProcess = process == null || process.equalsIgnoreCase(w.process());
            boolean sameTitle = title == null || title.equals(w.title());
            if (sameProcess && sameTitle) {
                return Optional.of(w.handle());
            }
        }
        return Optional.empty();
    }

    /**
     * Восстановление окна из свёрнутого состояния и вывод вперёд (AttachThreadInput, как в app.launch).
     * true, если окно стало активным.
     */
    public static boolean restore(HWND window) {
        WindowFocus.focus(window);
        return WindowTarget.isActive(window);
    }
}
