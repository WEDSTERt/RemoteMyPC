package ru.pult.pc.scripts;

import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;

import java.util.Optional;

/**
 * Поиск окна и проверка его активности (docs/protocol.md, раздел 8.1).
 * Целевое окно — то, что нашёл wait_window; перед каждым шагом ввода оно должно быть на переднем плане.
 */
public final class WindowTarget {

    /** Найденное окно: дескриптор, имя процесса и заголовок. */
    public record Found(HWND handle, String process, String title) {
    }

    /**
     * QueryFullProcessImageNameW из kernel32: работает с PROCESS_QUERY_LIMITED_INFORMATION,
     * в отличие от GetModuleBaseNameW, который требует права чтения памяти процесса.
     */
    interface Kernel32Ext extends com.sun.jna.Library {
        Kernel32Ext INSTANCE = com.sun.jna.Native.load("kernel32", Kernel32Ext.class, com.sun.jna.win32.W32APIOptions.DEFAULT_OPTIONS);

        boolean QueryFullProcessImageNameW(com.sun.jna.platform.win32.WinNT.HANDLE process, int flags, char[] name, int[] size);
    }

    /** Окно по имени процесса и/или подстроке заголовка. Пусто, если подходящего нет. */
    public static Optional<Found> find(String process, String title) {
        Found[] result = new Found[1];
        User32.INSTANCE.EnumWindows((hwnd, data) -> {
            if (!User32.INSTANCE.IsWindowVisible(hwnd)) {
                return true;
            }
            String windowTitle = windowText(hwnd);
            if (windowTitle.isEmpty()) {
                return true;
            }
            String proc = processName(hwnd);
            boolean byProcess = process == null || process.equalsIgnoreCase(proc);
            boolean byTitle = title == null || windowTitle.contains(title);
            if (byProcess && byTitle) {
                result[0] = new Found(hwnd, proc, windowTitle);
                return false;
            }
            return true;
        }, null);
        return Optional.ofNullable(result[0]);
    }

    /** true, если это окно сейчас на переднем плане. */
    public static boolean isActive(HWND target) {
        HWND foreground = User32.INSTANCE.GetForegroundWindow();
        return foreground != null && target != null && foreground.getPointer().equals(target.getPointer());
    }

    public static String windowText(HWND hwnd) {
        char[] buf = new char[512];
        int len = User32.INSTANCE.GetWindowText(hwnd, buf, buf.length);
        return len <= 0 ? "" : new String(buf, 0, len);
    }

    /** Полный путь exe процесса окна или null (версия 1.13: сопоставление окна с программой). */
    public static String exePathOf(HWND hwnd) {
        com.sun.jna.ptr.IntByReference pid = new com.sun.jna.ptr.IntByReference();
        User32.INSTANCE.GetWindowThreadProcessId(hwnd, pid);
        com.sun.jna.platform.win32.WinNT.HANDLE process = com.sun.jna.platform.win32.Kernel32.INSTANCE
                .OpenProcess(0x1000, false, pid.getValue());
        if (process == null) {
            return null;
        }
        try {
            char[] buf = new char[1024];
            int[] size = new int[]{ buf.length };
            if (!Kernel32Ext.INSTANCE.QueryFullProcessImageNameW(process, 0, buf, size)) {
                return null;
            }
            return new String(buf, 0, size[0]);
        } catch (Throwable e) {
            return null;
        } finally {
            com.sun.jna.platform.win32.Kernel32.INSTANCE.CloseHandle(process);
        }
    }

    public static String processName(HWND hwnd) {
        String full = exePathOf(hwnd);
        if (full == null) {
            return "";
        }
        String file = full.substring(full.lastIndexOf('\\') + 1);
        return file.endsWith(".exe") ? file.substring(0, file.length() - 4) : file;
    }
}
