package ru.pult.pc.tray;

import java.awt.AWTException;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import java.util.Objects;
import java.util.ResourceBundle;

/**
 * Иконка в системном трее (Windows). Меню и подсказки берутся из messages.properties.
 * Требование проекта: интерфейс на русском, строки в ресурсах.
 */
public final class TrayController {

    private static final int ICON_SIZE = 32;

    private final ResourceBundle messages;
    private final Runnable onExit;
    private final Runnable onShowStatus;
    private final Runnable onShowQr;
    private final Runnable onChooseExe;
    private final Runnable onEditScripts;
    private final Runnable onCombos;
    private TrayIcon trayIcon;

    /**
     * @param messages     ресурсы локализации
     * @param onShowStatus действие пункта «Статус» (показать состояние сервера)
     * @param onExit       действие пункта «Выход»
     */
    public TrayController(ResourceBundle messages, Runnable onShowStatus, Runnable onShowQr, Runnable onChooseExe, Runnable onEditScripts, Runnable onCombos, Runnable onExit) {
        this.messages = Objects.requireNonNull(messages, "messages");
        this.onShowStatus = Objects.requireNonNull(onShowStatus, "onShowStatus");
        this.onShowQr = Objects.requireNonNull(onShowQr, "onShowQr");
        this.onChooseExe = Objects.requireNonNull(onChooseExe, "onChooseExe");
        this.onEditScripts = Objects.requireNonNull(onEditScripts, "onEditScripts");
        this.onCombos = Objects.requireNonNull(onCombos, "onCombos");
        this.onExit = Objects.requireNonNull(onExit, "onExit");
    }

    /** Добавляет иконку в трей. Возвращает false, если трей недоступен в системе. */
    public boolean install() {
        if (!SystemTray.isSupported()) {
            return false;
        }
        PopupMenu menu = new PopupMenu();
        MenuItem status = new MenuItem(messages.getString("tray.menu.status"));
        status.addActionListener(e -> onShowStatus.run());
        MenuItem exit = new MenuItem(messages.getString("tray.menu.exit"));
        exit.addActionListener(e -> onExit.run());
        MenuItem showQr = new MenuItem(messages.getString("tray.menu.showqr"));
        showQr.addActionListener(e -> onShowQr.run());
        menu.add(status);
        menu.add(showQr);
        MenuItem chooseExe = new MenuItem("Выбрать exe для игры…");
        chooseExe.addActionListener(e -> onChooseExe.run());
        menu.add(chooseExe);
        MenuItem editScripts = new MenuItem("Редактор сценариев…");
        editScripts.addActionListener(e -> onEditScripts.run());
        menu.add(editScripts);
        MenuItem combos = new MenuItem("Комбинации…");
        combos.addActionListener(e -> onCombos.run());
        menu.add(combos);
        menu.addSeparator();
        menu.add(exit);

        trayIcon = new TrayIcon(createIcon(), messages.getString("tray.tooltip"), menu);
        trayIcon.setImageAutoSize(true);
        try {
            SystemTray.getSystemTray().add(trayIcon);
        } catch (AWTException e) {
            trayIcon = null;
            return false;
        }
        return true;
    }

    /** Удаляет иконку из трея. */
    public void uninstall() {
        if (trayIcon != null && SystemTray.isSupported()) {
            SystemTray.getSystemTray().remove(trayIcon);
            trayIcon = null;
        }
    }

    /** Показывает всплывающее уведомление в трее. */
    public void notify(String title, String text) {
        if (trayIcon != null) {
            trayIcon.displayMessage(title, text, TrayIcon.MessageType.INFO);
        }
    }

    /** Иконка рисуется программно: синий круг с буквой «П». Внешний файл не нужен. */
    private static Image createIcon() {
        BufferedImage img = new BufferedImage(ICON_SIZE, ICON_SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(new Color(0x1E88E5));
            g.fillOval(0, 0, ICON_SIZE, ICON_SIZE);
            g.setColor(Color.WHITE);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 20));
            var metrics = g.getFontMetrics();
            String letter = "П";
            int x = (ICON_SIZE - metrics.stringWidth(letter)) / 2;
            int y = (ICON_SIZE - metrics.getHeight()) / 2 + metrics.getAscent();
            g.drawString(letter, x, y);
        } finally {
            g.dispose();
        }
        return img;
    }
}
