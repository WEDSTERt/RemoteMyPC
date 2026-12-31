package ru.pult.pc.net;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Монитор окон (раздел 5.6, версия 1.15): событие только при изменении снимка. */
class WindowsMonitorTest {

    private final ObjectMapper m = new ObjectMapper();

    private ArrayNode snap(String... rows) {
        ArrayNode a = m.createArrayNode();
        for (String r : rows) {
            String[] p = r.split("\\|", -1);
            var o = a.addObject();
            o.put("windowId", Long.parseLong(p[0]));
            o.put("title", p[1]);
            o.put("process", p[2]);
            o.put("minimized", Boolean.parseBoolean(p[3]));
            if (p[4].isEmpty()) { o.putNull("appId"); } else { o.put("appId", p[4]); }
        }
        return a;
    }

    @Test
    void noEventWithoutChanges() {
        List<ArrayNode> sent = new ArrayList<>();
        ArrayNode s = snap("1|Без имени|Notepad|false|store-1");
        WindowsMonitor mon = new WindowsMonitor(() -> s, sent::add);
        mon.tick();
        mon.tick();
        mon.tick();
        assertEquals(1, sent.size(), "первый снимок отправлен, повторы — нет");
    }

    @Test
    void eventOnTitleChange() {
        List<ArrayNode> sent = new ArrayList<>();
        ArrayNode[] current = { snap("1|Без имени|Notepad|false|store-1") };
        WindowsMonitor mon = new WindowsMonitor(() -> current[0], sent::add);
        mon.tick();
        current[0] = snap("1|Текст.txt|Notepad|false|store-1");
        mon.tick();
        assertEquals(2, sent.size());
    }

    @Test
    void eventOnNewWindow() {
        List<ArrayNode> sent = new ArrayList<>();
        ArrayNode[] current = { snap("1|A|Notepad|false|store-1") };
        WindowsMonitor mon = new WindowsMonitor(() -> current[0], sent::add);
        mon.tick();
        current[0] = snap("1|A|Notepad|false|store-1", "2|B|Discord|false|startmenu-9");
        mon.tick();
        assertEquals(2, sent.size());
    }

    @Test
    void eventOnClosedWindow() {
        List<ArrayNode> sent = new ArrayList<>();
        ArrayNode[] current = { snap("1|A|Notepad|false|store-1", "2|B|Discord|false|startmenu-9") };
        WindowsMonitor mon = new WindowsMonitor(() -> current[0], sent::add);
        mon.tick();
        current[0] = snap("1|A|Notepad|false|store-1");
        mon.tick();
        assertEquals(2, sent.size());
    }

    @Test
    void eventOnMinimizeChange() {
        List<ArrayNode> sent = new ArrayList<>();
        ArrayNode[] current = { snap("1|A|Notepad|false|store-1") };
        WindowsMonitor mon = new WindowsMonitor(() -> current[0], sent::add);
        mon.tick();
        current[0] = snap("1|A|Notepad|true|store-1");
        mon.tick();
        assertEquals(2, sent.size());
    }

    @Test
    void eventOnAppIdChange() {
        List<ArrayNode> sent = new ArrayList<>();
        ArrayNode[] current = { snap("1|A|Notepad|false|") };
        WindowsMonitor mon = new WindowsMonitor(() -> current[0], sent::add);
        mon.tick();
        current[0] = snap("1|A|Notepad|false|store-1");
        mon.tick();
        assertEquals(2, sent.size());
    }

    @Test
    void orderDoesNotMatter() {
        assertTrue(WindowsMonitor.sameWindows(
                snap("1|A|Notepad|false|x", "2|B|Discord|false|y"),
                snap("2|B|Discord|false|y", "1|A|Notepad|false|x")));
    }

    @Test
    void nullSnapshotsCompareCorrectly() {
        assertTrue(WindowsMonitor.sameWindows(null, null));
        assertFalse(WindowsMonitor.sameWindows(null, snap("1|A|N|false|")));
    }
}