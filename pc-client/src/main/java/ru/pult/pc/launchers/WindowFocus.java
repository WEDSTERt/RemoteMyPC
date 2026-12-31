package ru.pult.pc.launchers;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.win32.W32APIOptions;

/**
 * Вывод окна вперёд через AttachThreadInput (тот же приём, что у app.launch).
 * Голый SetForegroundWindow из фонового процесса Windows игнорирует, поэтому фокус
 * передаётся через поток текущего переднего окна. Восстанавливает свёрнутое окно.
 */
public final class WindowFocus {

    /** Интерфейс для AttachThreadInput и GetCurrentThreadId, которых нет в JNA-platform. */
    interface Native32 extends Library {
        Native32 INSTANCE = Native.load("user32", Native32.class, W32APIOptions.DEFAULT_OPTIONS);

        boolean AttachThreadInput(int idAttach, int idAttachTo, boolean fAttach);
    }

    private WindowFocus() {
    }

    /** Восстанавливает окно из свёрнутого состояния и выводит его на передний план. */
    public static void focus(HWND window) {
        HWND foreground = User32.INSTANCE.GetForegroundWindow();
        int fgThread = User32.INSTANCE.GetWindowThreadProcessId(foreground, null);
        int myThread = Kernel.currentThreadId();
        boolean attached = fgThread != 0 && fgThread != myThread
                && Native32.INSTANCE.AttachThreadInput(myThread, fgThread, true);
        try {
            User32.INSTANCE.ShowWindow(window, User32.SW_RESTORE);
            User32.INSTANCE.BringWindowToTop(window);
            User32.INSTANCE.SetForegroundWindow(window);
        } finally {
            if (attached) {
                Native32.INSTANCE.AttachThreadInput(myThread, fgThread, false);
            }
        }
    }

    /** GetCurrentThreadId из kernel32. */
    private static final class Kernel {
        interface K32 extends Library {
            K32 INSTANCE = Native.load("kernel32", K32.class, W32APIOptions.DEFAULT_OPTIONS);

            int GetCurrentThreadId();
        }

        static int currentThreadId() {
            return K32.INSTANCE.GetCurrentThreadId();
        }
    }
}