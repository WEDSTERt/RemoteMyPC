package ru.pult.pc.net;

import com.sun.jna.Callback;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HMODULE;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.LRESULT;
import com.sun.jna.platform.win32.WinDef.POINT;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinUser.MSG;

/**
 * Запись ввода через низкоуровневые хуки (версия 1.16). WH_KEYBOARD_LL и WH_MOUSE_LL видят события устройств
 * раньше любых окон и не зависят от фокуса. Проверено: в игре хуки получают клавиши и движения.
 * Горячая клавиша Ctrl+F7 — RegisterHotKey в том же потоке с циклом сообщений.
 * Нажатия, помеченные как INJECTED (например, от воспроизведения сценария), не записываются.
 */
public final class RecordingHook {

    static final int HOTKEY_ID = 0x5046; // "PF"
    static final int MOD_CONTROL = 0x0002;
    static final int VK_HOTKEY = 0x76; // F7
    static final int WM_HOTKEY = 0x0312;
    static final int WM_QUIT = 0x0012;
    static final int WH_KEYBOARD_LL = 13;
    static final int WH_MOUSE_LL = 14;
    static final int WM_KEYDOWN = 0x0100;
    static final int WM_KEYUP = 0x0101;
    static final int WM_SYSKEYDOWN = 0x0104;
    static final int WM_SYSKEYUP = 0x0105;
    static final int WM_MOUSEMOVE = 0x0200;
    static final int WM_LBUTTONDOWN = 0x0201;
    static final int WM_LBUTTONUP = 0x0202;
    static final int WM_RBUTTONDOWN = 0x0204;
    static final int WM_RBUTTONUP = 0x0205;
    static final int WM_MBUTTONDOWN = 0x0207;
    static final int WM_MBUTTONUP = 0x0208;
    static final int LLKHF_INJECTED = 0x10;
    static final int LLMHF_INJECTED = 0x01;

    /** Подписчик записи: получает нажатия, отпускания, движение и переключение горячей клавишей. */
    public interface Listener {
        void onMouseDown(String button, int screenX, int screenY, long at);
        void onMouseMove(int screenX, int screenY, long at);
        void onMouseUp(String button, int screenX, int screenY, long at);
        /** unicode — символ по раскладке (0, если клавиша не печатает символ). */
        void onKeyDown(int vk, int unicode, boolean shift, boolean ctrl, boolean alt, long at);
        void onKeyUp(int vk, long at);
        /** Переключение записи горячей клавишей. */
        void onToggle();
        /** true, пока идёт запись: только тогда события передаются подписчику. */
        boolean isRecording();
    }

    /** Обработчик низкоуровневого хука. */
    public interface HookProc extends Callback {
        LRESULT invoke(int nCode, WPARAM wParam, LPARAM lParam);
    }

    /** KBDLLHOOKSTRUCT. */
    @Structure.FieldOrder({"vkCode", "scanCode", "flags", "time", "dwExtraInfo"})
    public static class KbdLlHookStruct extends Structure {
        public int vkCode;
        public int scanCode;
        public int flags;
        public int time;
        public Pointer dwExtraInfo;
        public KbdLlHookStruct(Pointer p) { super(p); read(); }
    }

    /** MSLLHOOKSTRUCT. */
    @Structure.FieldOrder({"pt", "mouseData", "flags", "time", "dwExtraInfo"})
    public static class MsLlHookStruct extends Structure {
        public POINT pt;
        public int mouseData;
        public int flags;
        public int time;
        public Pointer dwExtraInfo;
        public MsLlHookStruct(Pointer p) { super(p); read(); }
    }

    /** Функции хуков и раскладки, которых нет в JNA-platform. */
    interface HookApi extends Library {
        HookApi INSTANCE = Native.load("user32", HookApi.class);
        Pointer SetWindowsHookExW(int idHook, HookProc lpfn, HMODULE hmod, int dwThreadId);
        LRESULT CallNextHookEx(Pointer hhk, int nCode, WPARAM wParam, LPARAM lParam);
        boolean UnhookWindowsHookEx(Pointer hhk);
        Pointer GetKeyboardLayout(int idThread);
        int ToUnicodeEx(int wVirtKey, int wScanCode, byte[] lpKeyState, char[] pwszBuff, int cchBuff, int wFlags, Pointer dwhkl);
    }

    private final Listener listener;
    /** Состояние клавиш по событиям хука: нужно для модификаторов и символов раскладки. */
    private final boolean[] keyDown = new boolean[256];
    private boolean hotkeyDown;
    private volatile boolean running;
    private volatile long threadId;
    private Thread thread;
    private HookProc keyboardProc;
    private HookProc mouseProc;

    public RecordingHook(Listener listener) {
        this.listener = listener;
    }

    /** Запуск потока: хуки клавиатуры и мыши, горячая клавиша, цикл сообщений. */
    public synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread(this::run, "pult-recording-hooks");
        thread.setDaemon(true);
        thread.start();
    }

    public synchronized void stop() {
        running = false;
        if (threadId != 0) {
            User32.INSTANCE.PostThreadMessage((int) threadId, WM_QUIT, null, null);
        }
    }

    private void run() {
        threadId = Kernel32.INSTANCE.GetCurrentThreadId();
        HMODULE module = Kernel32.INSTANCE.GetModuleHandle(null);
        keyboardProc = (nCode, wParam, lParam) -> onKeyboard(nCode, wParam, lParam);
        mouseProc = (nCode, wParam, lParam) -> onMouse(nCode, wParam, lParam);
        Pointer keyboardHook = HookApi.INSTANCE.SetWindowsHookExW(WH_KEYBOARD_LL, keyboardProc, module, 0);
        Pointer mouseHook = HookApi.INSTANCE.SetWindowsHookExW(WH_MOUSE_LL, mouseProc, module, 0);
        User32.INSTANCE.RegisterHotKey(null, HOTKEY_ID, MOD_CONTROL, VK_HOTKEY);
        MSG msg = new MSG();
        while (running && User32.INSTANCE.GetMessage(msg, null, 0, 0) != 0) {
            if (msg.message == WM_HOTKEY && msg.wParam.intValue() == HOTKEY_ID) {
                listener.onToggle();
                continue;
            }
            User32.INSTANCE.DispatchMessage(msg);
        }
        User32.INSTANCE.UnregisterHotKey(null, HOTKEY_ID);
        if (keyboardHook != null) HookApi.INSTANCE.UnhookWindowsHookEx(keyboardHook);
        if (mouseHook != null) HookApi.INSTANCE.UnhookWindowsHookEx(mouseHook);
    }

    private LRESULT onKeyboard(int nCode, WPARAM wParam, LPARAM lParam) {
        if (nCode >= 0) {
            int msg = wParam.intValue();
            boolean down = msg == WM_KEYDOWN || msg == WM_SYSKEYDOWN;
            boolean up = msg == WM_KEYUP || msg == WM_SYSKEYUP;
            if (down || up) {
                KbdLlHookStruct k = new KbdLlHookStruct(new Pointer(lParam.longValue()));
                if ((k.flags & LLKHF_INJECTED) == 0) {
                    handleKey(k.vkCode, k.scanCode, down);
                }
            }
        }
        return HookApi.INSTANCE.CallNextHookEx(null, nCode, wParam, lParam);
    }

    private void handleKey(int vk, int scan, boolean down) {
        keyDown[vk & 0xFF] = down;
        // Горячая клавиша Ctrl+F7 в запись не попадает: ни нажатием, ни отпусканием.
        if (vk == VK_HOTKEY) {
            if (down) { hotkeyDown = true; return; }
            if (hotkeyDown) { hotkeyDown = false; return; }
        }
        if (!listener.isRecording()) return;
        long at = System.currentTimeMillis();
        if (down) {
            boolean shift = anyDown(0x10, 0xA0, 0xA1);
            boolean ctrl = anyDown(0x11, 0xA2, 0xA3);
            boolean alt = anyDown(0x12, 0xA4, 0xA5);
            int unicode = (ctrl || alt) ? 0 : unicodeOf(vk, scan);
            listener.onKeyDown(vk, unicode, shift, ctrl, alt, at);
        } else {
            listener.onKeyUp(vk, at);
        }
    }

    private LRESULT onMouse(int nCode, WPARAM wParam, LPARAM lParam) {
        if (nCode >= 0) {
            MsLlHookStruct m = new MsLlHookStruct(new Pointer(lParam.longValue()));
            if ((m.flags & LLMHF_INJECTED) == 0 && listener.isRecording()) {
                long at = System.currentTimeMillis();
                int msg = wParam.intValue();
                int x = m.pt.x;
                int y = m.pt.y;
                switch (msg) {
                    case WM_MOUSEMOVE -> listener.onMouseMove(x, y, at);
                    case WM_LBUTTONDOWN -> listener.onMouseDown("left", x, y, at);
                    case WM_LBUTTONUP -> listener.onMouseUp("left", x, y, at);
                    case WM_RBUTTONDOWN -> listener.onMouseDown("right", x, y, at);
                    case WM_RBUTTONUP -> listener.onMouseUp("right", x, y, at);
                    case WM_MBUTTONDOWN -> listener.onMouseDown("middle", x, y, at);
                    case WM_MBUTTONUP -> listener.onMouseUp("middle", x, y, at);
                    default -> { }
                }
            }
        }
        return HookApi.INSTANCE.CallNextHookEx(null, nCode, wParam, lParam);
    }

    private boolean anyDown(int... vks) {
        for (int vk : vks) {
            if (keyDown[vk]) return true;
        }
        return false;
    }

    /** Символ по раскладке активного окна и состоянию клавиш из хука (0, если символа нет). */
    private int unicodeOf(int vk, int scan) {
        byte[] state = new byte[256];
        for (int i = 0; i < 256; i++) {
            state[i] = (byte) (keyDown[i] ? 0x80 : 0);
        }
        if (anyDown(0x10, 0xA0, 0xA1)) state[0x10] = (byte) 0x80;
        if (anyDown(0x11, 0xA2, 0xA3)) state[0x11] = (byte) 0x80;
        if (anyDown(0x12, 0xA4, 0xA5)) state[0x12] = (byte) 0x80;
        HWND fg = User32.INSTANCE.GetForegroundWindow();
        int thread = fg == null ? 0 : User32.INSTANCE.GetWindowThreadProcessId(fg, null);
        Pointer layout = HookApi.INSTANCE.GetKeyboardLayout(thread);
        char[] out = new char[4];
        int n = HookApi.INSTANCE.ToUnicodeEx(vk, scan, state, out, out.length, 0, layout);
        return n == 1 ? out[0] : 0;
    }
}
