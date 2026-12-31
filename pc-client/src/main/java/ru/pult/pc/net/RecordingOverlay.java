package ru.pult.pc.net;

import javax.swing.JLabel;
import javax.swing.JWindow;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.BorderFactory;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Toolkit;

/**
 * Индикатор записи сценария поверх всех окон, справа сверху (версия 1.16).
 * Показывает «REC» с таймером во время записи и итог после остановки. Окно не забирает фокус:
 * запись ведётся в активной программе, и её фокус должен остаться.
 */
public final class RecordingOverlay {

    /** Сколько показывать итог после остановки, мс. */
    static final int RESULT_VISIBLE_MS = 4000;
    private static final int MARGIN = 16;

    private JWindow window;
    private JLabel label;
    private Timer tick;
    private Timer hide;
    private long startedAt;
    private String process = "";

    /** Формат длительности: мм:сс (или ч:мм:сс, если больше часа). */
    static String formatElapsed(long millis) {
        long total = Math.max(0, millis) / 1000;
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, s) : String.format("%02d:%02d", m, s);
    }

    /** Текст индикатора во время записи. */
    static String recordingText(String process, long elapsedMs) {
        return "\u25CF REC " + formatElapsed(elapsedMs) + "  " + process;
    }

    /** Начало записи: индикатор с таймером. Вызывается из любого потока. */
    public void started(String process, long at) {
        javax.swing.SwingUtilities.invokeLater(() -> {
            this.process = process;
            this.startedAt = at;
            ensureWindow();
            if (hide != null) hide.stop();
            label.setText(recordingText(process, 0));
            window.setVisible(true);
            if (tick != null) tick.stop();
            tick = new Timer(1000, e -> label.setText(recordingText(this.process, System.currentTimeMillis() - startedAt)));
            tick.start();
        });
    }

    /** Конец записи: итог на несколько секунд, затем скрытие. */
    public void stopped(String message) {
        javax.swing.SwingUtilities.invokeLater(() -> {
            if (tick != null) tick.stop();
            ensureWindow();
            label.setText(message);
            window.setVisible(true);
            if (hide != null) hide.stop();
            hide = new Timer(RESULT_VISIBLE_MS, e -> window.setVisible(false));
            hide.setRepeats(false);
            hide.start();
        });
    }

    /** Выполнение сценария: название и текущий шаг (версия 1.16). Вызывается из любого потока. */
    public void runStep(String scriptName, int stepIndex, int stepsTotal) {
        javax.swing.SwingUtilities.invokeLater(() -> {
            if (tick != null) tick.stop();
            if (hide != null) hide.stop();
            ensureWindow();
            label.setText("\u25B6 " + scriptName + "  " + (stepIndex + 1) + "/" + stepsTotal);
            window.setVisible(true);
        });
    }

    /** Итог выполнения сценария: на несколько секунд, затем скрытие. */
    public void runFinished(String text) {
        stopped(text);
    }
    private void ensureWindow() {
        if (window != null) return;
        window = new JWindow();
        window.setAlwaysOnTop(true);
        window.setFocusableWindowState(false);
        label = new JLabel(" ", SwingConstants.CENTER);
        label.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
        label.setForeground(Color.WHITE);
        label.setOpaque(true);
        label.setBackground(new Color(0xB00020));
        label.setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 14));
        window.getContentPane().setLayout(new BorderLayout());
        window.getContentPane().add(label, BorderLayout.CENTER);
        window.setSize(new Dimension(320, 40));
        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        window.setLocation(screen.width - 320 - MARGIN, MARGIN);
    }
}
