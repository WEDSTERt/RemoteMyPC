package ru.pult.pc.input;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.POINT;
import com.sun.jna.platform.win32.WinDef.RECT;
import com.sun.jna.win32.W32APIOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Ввод через Win32 SendInput (docs/protocol.md, раздел 8 и 11).
 * Клавиши — по виртуальным кодам; текст — по Unicode (KEYEVENTF_UNICODE), чтобы не зависеть от раскладки.
 * Мышь — абсолютные координаты 0..65535 в пространстве виртуального экрана (несколько мониторов).
 * Координаты шагов задаются в процентах клиентской области окна и пересчитываются здесь.
 */
public final class Win32Input {

    /** Интерфейс user32 с SendInput и GetCursorPos. */
    public interface Native32 extends com.sun.jna.Library {
        Native32 INSTANCE = Native.load("user32", Native32.class, W32APIOptions.DEFAULT_OPTIONS);

        int SendInput(int count, Input[] inputs, int size);

        /** Скан-код по виртуальному коду (uMapType 0 = MAPVK_VK_TO_VSC). */
        int MapVirtualKeyW(int uCode, int uMapType);

        /** Клавиша для символа в раскладке: младший байт — VK, следующий — состояние Shift (бит 0). -1 — нет. */
        short VkKeyScanExW(char ch, long dwhkl);

        com.sun.jna.Pointer GetKeyboardLayout(int idThread);

        int GetSystemMetrics(int index);

        boolean ClientToScreen(HWND hWnd, POINT point);
    }

    static final int INPUT_MOUSE = 0;
    static final int INPUT_KEYBOARD = 1;

    static final int KEYEVENTF_KEYUP = 0x0002;
    static final int KEYEVENTF_UNICODE = 0x0004;
    static final int KEYEVENTF_MOVE = 0x0001;
    static final int KEYEVENTF_EXTENDEDKEY = 0x0001;
    static final int KEYEVENTF_SCANCODE = 0x0008;
    static final int KEYEVENTF_ABSOLUTE = 0x8000;
    static final int KEYEVENTF_VIRTUALDESK = 0x4000;
    static final int MOUSEEVENTF_LEFTDOWN = 0x0002;
    static final int MOUSEEVENTF_LEFTUP = 0x0004;
    static final int MOUSEEVENTF_RIGHTDOWN = 0x0008;
    static final int MOUSEEVENTF_RIGHTUP = 0x0010;
    static final int MOUSEEVENTF_MIDDLEDOWN = 0x0020;
    static final int MOUSEEVENTF_MIDDLEUP = 0x0040;

    public static final int SM_XVIRTUALSCREEN = 76;
    public static final int SM_YVIRTUALSCREEN = 77;
    public static final int SM_CXVIRTUALSCREEN = 78;
    public static final int SM_CYVIRTUALSCREEN = 79;

    /** Виртуальные коды клавиш (VK_*). */
    public static final Map<String, Integer> VK = Map.ofEntries(
            Map.entry("CTRL", 0x11), Map.entry("ALT", 0x12), Map.entry("SHIFT", 0x10), Map.entry("WIN", 0x5B),
            Map.entry("ENTER", 0x0D), Map.entry("ESC", 0x1B), Map.entry("TAB", 0x09), Map.entry("SPACE", 0x20),
            Map.entry("BACKSPACE", 0x08), Map.entry("DELETE", 0x2E), Map.entry("INSERT", 0x2D),
            Map.entry("HOME", 0x24), Map.entry("END", 0x23), Map.entry("PAGEUP", 0x21), Map.entry("PAGEDOWN", 0x22),
            Map.entry("UP", 0x26), Map.entry("DOWN", 0x28), Map.entry("LEFT", 0x25), Map.entry("RIGHT", 0x27));

    /** Одно событие SendInput. Структура INPUT: тип + union (мышь/клавиатура). */
    @Structure.FieldOrder({"type", "union"})
    public static class Input extends Structure {
        public int type;
        public InputUnion union;

        public Input() {
            union = new InputUnion();
        }

    }

    /**
     * Union в Win32: все варианты накладываются друг на друга, размер — по самому большому (32 байта).
     * Обычная Structure дала бы сумму размеров и неверный размер INPUT.
     */
    public static class InputUnion extends com.sun.jna.Union {
        public MouseInput mi;
        public KeyboardInput ki;

        public InputUnion() {
            mi = new MouseInput();
            ki = new KeyboardInput();
            setType(MouseInput.class);
        }
    }

    @Structure.FieldOrder({"dx", "dy", "mouseData", "dwFlags", "time", "dwExtraInfo"})
    public static class MouseInput extends Structure {
        public int dx;
        public int dy;
        public int mouseData;
        public int dwFlags;
        public int time;
        public Pointer dwExtraInfo;
    }

    @Structure.FieldOrder({"wVk", "wScan", "dwFlags", "time", "dwExtraInfo"})
    public static class KeyboardInput extends Structure {
        public short wVk;
        public short wScan;
        public int dwFlags;
        public int time;
        public Pointer dwExtraInfo;
    }

    /** Пересчёт процентов клиентской области окна в абсолютные координаты виртуального экрана. */
    public static int[] toScreenPoint(HWND window, double xPercent, double yPercent) {
        RECT client = clientRect(window);
        int width = client.right - client.left;
        int height = client.bottom - client.top;
        POINT origin = new POINT();
        origin.x = client.left;
        origin.y = client.top;
        int x = origin.x + (int) Math.round(width * xPercent / 100.0);
        int y = origin.y + (int) Math.round(height * yPercent / 100.0);
        return new int[]{x, y};
    }

    /**
     * Текущая позиция курсора в процентах клиентской области окна (этап 6: захват координат).
     * null, если курсор вне окна.
     */
    public static double[] cursorPercent(HWND window) {
        POINT p = new POINT();
        User32.INSTANCE.GetCursorPos(p);
        RECT c = clientRect(window);
        if (!ru.pult.pc.scripts.CoordinateMath.inside(p.x, p.y, c.left, c.top, c.right - c.left, c.bottom - c.top)) {
            return null;
        }
        return ru.pult.pc.scripts.CoordinateMath.toPercent(p.x, p.y, c.left, c.top, c.right - c.left, c.bottom - c.top);
    }
    /** Абсолютная координата 0..65535 по виртуальному экрану (раздел 8: несколько мониторов). */
    public static int[] toAbsolute(int screenX, int screenY) {
        int vx = Native32.INSTANCE.GetSystemMetrics(SM_XVIRTUALSCREEN);
        int vy = Native32.INSTANCE.GetSystemMetrics(SM_YVIRTUALSCREEN);
        int vw = Math.max(1, Native32.INSTANCE.GetSystemMetrics(SM_CXVIRTUALSCREEN));
        int vh = Math.max(1, Native32.INSTANCE.GetSystemMetrics(SM_CYVIRTUALSCREEN));
        long ax = Math.round((screenX - vx) * 65535.0 / (vw - 1));
        long ay = Math.round((screenY - vy) * 65535.0 / (vh - 1));
        return new int[]{(int) ax, (int) ay};
    }

    /** Перемещение курсора в точку клиентской области окна. */
    public static void moveTo(HWND window, double xPercent, double yPercent) {
        int[] screen = toScreenPoint(window, xPercent, yPercent);
        int[] abs = toAbsolute(screen[0], screen[1]);
        Input move = mouse(abs[0], abs[1], KEYEVENTF_MOVE | KEYEVENTF_ABSOLUTE | KEYEVENTF_VIRTUALDESK, 0);
        send(move);
    }

    /** Клик в текущей позиции курсора. */
    public static void click(String button, int count) {
        int down;
        int up;
        switch (button) {
            case "right" -> { down = MOUSEEVENTF_RIGHTDOWN; up = MOUSEEVENTF_RIGHTUP; }
            case "middle" -> { down = MOUSEEVENTF_MIDDLEDOWN; up = MOUSEEVENTF_MIDDLEUP; }
            default -> { down = MOUSEEVENTF_LEFTDOWN; up = MOUSEEVENTF_LEFTUP; }
        }
        for (int i = 0; i < count; i++) {
            send(mouse(0, 0, down, 0), mouse(0, 0, up, 0));
        }
    }

    /**
     * Нажатие сочетания вида Ctrl+Shift+S: модификаторы нажимаются по порядку,
     * основная клавиша — нажатием и отпусканием, затем модификаторы отпускаются в обратном порядке.
     */
    public static void key(String keys) {
        String[] parts = keys.split("\\+");
        List<Integer> codes = new ArrayList<>();
        for (String p : parts) {
            codes.add(vkOf(p));
        }
        List<Input> events = new ArrayList<>();
        for (int code : codes) {
            events.add(keyboard(code, 0));
        }
        for (int i = codes.size() - 1; i >= 0; i--) {
            events.add(keyboard(codes.get(i), KEYEVENTF_KEYUP));
        }
        send(events.toArray(new Input[0]));
    }

    /** Ввод строки через Unicode: каждый символ как пара нажатие/отпускание. */
    public static void text(String value) {
        // Символ, который есть на клавиатуре текущей раскладки, нажимается как клавиша (скан-код, Shift при необходимости);
        // остальные — через Unicode. Каждый символ отправляется отдельно с паузой: при пачке Unicode-события теряются (версия 1.17).
        long layout = currentLayout();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            List<Input> events = new ArrayList<>();
            short r = Native32.INSTANCE.VkKeyScanExW(c, layout);
            if (r == -1) {
                events.add(unicode(c, 0));
                events.add(unicode(c, KEYEVENTF_KEYUP));
            } else {
                int vk = r & 0xFF;
                boolean shift = ((r >> 8) & 1) != 0;
                if (shift) events.add(keyboard(0x10, 0));
                events.add(keyboard(vk, 0));
                events.add(keyboard(vk, KEYEVENTF_KEYUP));
                if (shift) events.add(keyboard(0x10, KEYEVENTF_KEYUP));
            }
            send(events.toArray(new Input[0]));
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
    /** Раскладка активного окна (потока фокуса), иначе раскладка текущего потока. */
    static long currentLayout() {
        com.sun.jna.platform.win32.WinDef.HWND fg = User32.INSTANCE.GetForegroundWindow();
        int thread = fg == null ? 0 : User32.INSTANCE.GetWindowThreadProcessId(fg, null);
        return Pointer.nativeValue(Native32.INSTANCE.GetKeyboardLayout(thread));
    }

    /** Нажатие (down=true) или отпускание одной клавиши (версия 1.16: key_down / key_up). */
    public static void keyEvent(String key, boolean down) {
        send(keyboard(vkOf(key), down ? 0 : KEYEVENTF_KEYUP));
    }

    /**
     * Нажатие или отпускание кнопки мыши в текущей позиции курсора (версия 1.16: mouse_down / mouse_up).
     * Кнопка: left, right, middle.
     */
    public static void mouseButton(String button, boolean down) {
        int flag = switch (button == null ? "left" : button) {
            case "right" -> down ? MOUSEEVENTF_RIGHTDOWN : MOUSEEVENTF_RIGHTUP;
            case "middle" -> down ? MOUSEEVENTF_MIDDLEDOWN : MOUSEEVENTF_MIDDLEUP;
            default -> down ? MOUSEEVENTF_LEFTDOWN : MOUSEEVENTF_LEFTUP;
        };
        send(mouse(0, 0, flag, 0));
    }
    public static int vkOf(String name) {
        String upper = name.toUpperCase(java.util.Locale.ROOT);
        Integer named = VK.get(upper);
        if (named != null) {
            return named;
        }
        if (upper.length() == 1) {
            return upper.charAt(0);
        }
        if (upper.matches("F([1-9]|1[0-2])")) {
            return 0x70 + Integer.parseInt(upper.substring(1)) - 1;
        }
        throw new IllegalArgumentException("Неизвестная клавиша: " + name);
    }

    static Input keyboard(int vk, int flags) {
        Input in = new Input();
        in.type = INPUT_KEYBOARD;
        in.union.setType(KeyboardInput.class);
        // Игры читают клавиатуру по скан-кодам: без него события часто игнорируются (версия 1.16).
        int scan = Native32.INSTANCE.MapVirtualKeyW(vk, 0);
        in.union.ki.wVk = (short) vk;
        in.union.ki.wScan = (short) scan;
        int extended = isExtendedKey(vk) ? KEYEVENTF_EXTENDEDKEY : 0;
        in.union.ki.dwFlags = flags | KEYEVENTF_SCANCODE | extended;
        return in;
    }

    /** Клавиши с расширенным скан-кодом (E0): стрелки, Insert/Delete, Home/End, PgUp/PgDn, правые Ctrl/Alt, Win. */
    static boolean isExtendedKey(int vk) {
        return (vk >= 0x21 && vk <= 0x28) || vk == 0x2D || vk == 0x2E || vk == 0x5B || vk == 0x5C
                || vk == 0xA3 || vk == 0xA5 || vk == 0x6F || vk == 0x90;
    }

    static Input unicode(char c, int flags) {
        Input in = new Input();
        in.type = INPUT_KEYBOARD;
        in.union.setType(KeyboardInput.class);
        in.union.ki.wVk = 0;
        in.union.ki.wScan = (short) c;
        in.union.ki.dwFlags = KEYEVENTF_UNICODE | flags;
        return in;
    }

    static Input mouse(int dx, int dy, int flags, int data) {
        Input in = new Input();
        in.type = INPUT_MOUSE;
        in.union.setType(MouseInput.class);
        in.union.mi.dx = dx;
        in.union.mi.dy = dy;
        in.union.mi.mouseData = data;
        in.union.mi.dwFlags = flags;
        return in;
    }

    /**
     * Отправка событий. JNA требует, чтобы элементы массива структур лежали в одном непрерывном
     * блоке памяти: копируем события в массив, выделенный через toArray(n).
     */
    public static void send(Input... inputs) {
        if (inputs.length == 0) {
            return;
        }
        Input[] block = (Input[]) new Input().toArray(inputs.length);
        for (int i = 0; i < inputs.length; i++) {
            copyEvent(inputs[i], block[i]);
        }
        int sent = Native32.INSTANCE.SendInput(block.length, block, block[0].size());
        if (sent != block.length) {
            throw new IllegalStateException("SendInput передал " + sent + " из " + block.length
                    + " событий: возможно, окно с более высокими правами (UIPI)");
        }
    }

    /** Переносит поля одного события в элемент непрерывного блока. */
    static void copyEvent(Input from, Input to) {
        to.type = from.type;
        if (from.type == INPUT_KEYBOARD) {
            to.union.setType(KeyboardInput.class);
            to.union.ki.wVk = from.union.ki.wVk;
            to.union.ki.wScan = from.union.ki.wScan;
            to.union.ki.dwFlags = from.union.ki.dwFlags;
            to.union.ki.time = 0;
        } else {
            to.union.setType(MouseInput.class);
            to.union.mi.dx = from.union.mi.dx;
            to.union.mi.dy = from.union.mi.dy;
            to.union.mi.mouseData = from.union.mi.mouseData;
            to.union.mi.dwFlags = from.union.mi.dwFlags;
            to.union.mi.time = 0;
        }
        to.write();
    }
    /** Клиентская область окна в экранных координатах: {left, top, width, height} (версия 1.16, запись). */
    public static int[] clientRectOf(HWND window) {
        RECT c = clientRect(window);
        return new int[]{c.left, c.top, c.right - c.left, c.bottom - c.top};
    }
    static RECT clientRect(HWND window) {
        RECT r = new RECT();
        User32.INSTANCE.GetClientRect(window, r);
        POINT topLeft = new POINT();
        topLeft.x = 0;
        topLeft.y = 0;
        Native32.INSTANCE.ClientToScreen(window, topLeft);
        RECT out = new RECT();
        out.left = topLeft.x;
        out.top = topLeft.y;
        out.right = topLeft.x + (r.right - r.left);
        out.bottom = topLeft.y + (r.bottom - r.top);
        return out;
    }
}
