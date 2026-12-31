package ru.pult.pc.combos;

import ru.pult.pc.scripts.ScriptStore;
import ru.pult.pc.storage.AppRegistry;

import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;

/**
 * Редактор комбинаций (версия 1.17): список комбинаций, шаги launch / tray / script / delay,
 * сохранение и запуск на ПК. Запуск выполняется в отдельном потоке, статус — в строке внизу.
 */
public final class ComboEditorWindow {

    private static final String[] TYPES = {"launch", "tray", "script", "delay"};
    private static final String[] TYPE_LABELS = {"Запустить программу", "Из трея", "Сценарий в окне", "Пауза"};

    private final ComboStore store;
    private final AppRegistry apps;
    private final ScriptStore scripts;
    private final ComboRunner runner;
    private final JFrame frame = new JFrame("Комбинации");

    private final DefaultListModel<String> comboModel = new DefaultListModel<>();
    private final JList<String> comboList = new JList<>(comboModel);
    private final JTextField nameField = new JTextField(20);
    private final DefaultListModel<String> stepModel = new DefaultListModel<>();
    private final JList<String> stepList = new JList<>(stepModel);
    private final JComboBox<String> typeBox = new JComboBox<>(TYPE_LABELS);
    private final JComboBox<AppItem> appBox = new JComboBox<>();
    private final JComboBox<ScriptItem> scriptBox = new JComboBox<>();
    private final JTextField delayField = new JTextField("10000", 8);
    private final JLabel status = new JLabel(" ");

    private final List<Combo.Step> steps = new ArrayList<>();
    private final List<AppItem> appMaster = new ArrayList<>();
    private final List<ScriptItem> scriptMaster = new ArrayList<>();
    private String currentId;

    /** Программа в выпадающем списке. */
    record AppItem(String appId, String name) {
        @Override public String toString() { return name; }
    }

    /** Сценарий в выпадающем списке; окно берётся из сценария (appId записан при записи). */
    record ScriptItem(String scriptId, String name, String appId) {
        @Override public String toString() { return name; }
    }

    private ComboEditorWindow(ComboStore store, AppRegistry apps, ScriptStore scripts, ComboRunner runner) {
        this.store = store;
        this.apps = apps;
        this.scripts = scripts;
        this.runner = runner;
        build();
        installSearch(appBox, appMaster);
        installSearch(scriptBox, scriptMaster);
        updateInputs();
        reloadCombos(null);
        reloadApps();
        reloadScripts();
    }

    /** Открывает редактор (вызывается из трея). Одна копия на приложение. */
    private static ComboEditorWindow instance;

    public static void open(ComboStore store, AppRegistry apps, ScriptStore scripts, ComboRunner runner) {
        SwingUtilities.invokeLater(() -> {
            if (instance == null || !instance.frame.isDisplayable()) {
                instance = new ComboEditorWindow(store, apps, scripts, runner);
            } else {
                // Окно уже открыто: программы и сценарии могли появиться после его создания.
                instance.reloadApps();
                instance.reloadScripts();
            }
            instance.frame.setLocationRelativeTo(null);
            instance.frame.setVisible(true);
        });
    }

    private void build() {
        comboList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        comboList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) onComboSelected();
        });
        stepList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        typeBox.addActionListener(e -> updateInputs());
        appBox.setPreferredSize(new java.awt.Dimension(420, 26));
        scriptBox.setPreferredSize(new java.awt.Dimension(380, 26));

        // Слева: комбинации.
        JPanel left = new JPanel(new BorderLayout(4, 4));
        left.setPreferredSize(new java.awt.Dimension(240, 400));
        left.add(new JScrollPane(comboList), BorderLayout.CENTER);
        JPanel leftButtons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        leftButtons.add(button("Новая", this::newCombo));
        leftButtons.add(button("Удалить", this::deleteCombo));
        left.add(leftButtons, BorderLayout.SOUTH);

        // Справа: название, шаги, добавление шага, порядок шагов.
        JPanel nameRow = new JPanel(new FlowLayout(FlowLayout.LEFT));
        nameRow.add(new JLabel("Название:"));
        nameField.setColumns(28);
        nameRow.add(nameField);

        JPanel stepsPanel = new JPanel(new BorderLayout(4, 4));
        stepsPanel.setBorder(javax.swing.BorderFactory.createTitledBorder("Шаги комбинации (выполняются сверху вниз)"));
        stepsPanel.add(new JScrollPane(stepList), BorderLayout.CENTER);
        JPanel orderRow = new JPanel(new FlowLayout(FlowLayout.LEFT));
        orderRow.add(button("Вверх", () -> moveStep(-1)));
        orderRow.add(button("Вниз", () -> moveStep(1)));
        orderRow.add(button("Удалить шаг", this::removeStep));
        stepsPanel.add(orderRow, BorderLayout.SOUTH);

        // Вертикальная раскладка: ряды получают свою высоту, поля не выталкиваются за пределы окна (версия 1.17).
        JPanel addPanel = new JPanel();
        addPanel.setLayout(new javax.swing.BoxLayout(addPanel, javax.swing.BoxLayout.Y_AXIS));
        addPanel.setBorder(javax.swing.BorderFactory.createTitledBorder("Добавить шаг"));
        JPanel addRow1 = new JPanel(new FlowLayout(FlowLayout.LEFT));
        addRow1.add(new JLabel("Тип:"));
        addRow1.add(typeBox);
        addRow1.add(new JLabel("Программа:"));
        addRow1.add(appBox);
        JPanel addRow2 = new JPanel(new FlowLayout(FlowLayout.LEFT));
        addRow2.add(new JLabel("Сценарий (для «Сценарий в окне»):"));
        addRow2.add(scriptBox);
        JPanel addRow3 = new JPanel(new FlowLayout(FlowLayout.LEFT));
        addRow3.add(new JLabel("Пауза, мс (для «Пауза»):"));
        addRow3.add(delayField);
        addRow3.add(button("Добавить шаг", this::addStep));
        addPanel.add(addRow1);
        addPanel.add(addRow2);
        addPanel.add(addRow3);

        JPanel right = new JPanel(new BorderLayout(6, 6));
        JPanel top = new JPanel(new BorderLayout());
        top.add(nameRow, BorderLayout.NORTH);
        top.add(stepsPanel, BorderLayout.CENTER);
        right.add(top, BorderLayout.CENTER);
        right.add(addPanel, BorderLayout.SOUTH);

        // Внизу: сохранение и запуск — всегда видны.
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.LEFT));
        bottom.add(button("Сохранить", this::saveCombo));
        bottom.add(button("Запустить", this::runCombo));
        bottom.add(button("Остановить", () -> runner.stop()));
        bottom.add(status);

        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(javax.swing.BorderFactory.createEmptyBorder(8, 8, 8, 8));
        root.add(left, BorderLayout.WEST);
        root.add(right, BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);
        frame.setContentPane(root);
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.setSize(1100, 680);
        frame.setMinimumSize(new java.awt.Dimension(900, 600));
        frame.setLocationRelativeTo(null);
    }
    /** Включает только поля, нужные выбранному типу шага (версия 1.17). */
    private void updateInputs() {
        String type = TYPES[Math.max(0, typeBox.getSelectedIndex())];
        appBox.setEnabled(type.equals("launch") || type.equals("tray"));
        scriptBox.setEnabled(type.equals("script"));
        delayField.setEnabled(type.equals("delay"));
    }

    private static JButton button(String text, Runnable action) {
        JButton b = new JButton(text);
        b.addActionListener(e -> action.run());
        return b;
    }

    private void reloadCombos(String selectId) {
        comboModel.clear();
        try {
            for (Combo c : store.all()) {
                comboModel.addElement(c.comboId() + "  " + c.name());
            }
        } catch (IOException e) {
            status.setText("Не удалось прочитать комбинации: " + e.getMessage());
        }
        if (selectId != null) {
            for (int i = 0; i < comboModel.size(); i++) {
                if (comboModel.get(i).startsWith(selectId + "  ")) {
                    comboList.setSelectedIndex(i);
                    return;
                }
            }
        }
    }

    /** Программы для выбора: все из реестра (включая скрытые) и программы, для которых уже есть сценарии (версия 1.17). */
    private void reloadApps() {
        appMaster.clear();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (AppRegistry.App app : apps.visible(true)) {
            if (seen.add(app.appId())) {
                appMaster.add(new AppItem(app.appId(), ru.pult.pc.storage.AppSources.withSource(app)));
            }
        }
        for (var s : scripts.all(null)) {
            if (s.appId() != null && seen.add(s.appId())) {
                String name = apps.find(s.appId()).map(AppRegistry.App::name).orElse(s.appId());
                appMaster.add(new AppItem(s.appId(), name));
            }
        }
        resetItems(appBox, appMaster);
    }

    private void reloadScripts() {
        scriptMaster.clear();
        for (var s : scripts.all(null)) {
            scriptMaster.add(new ScriptItem(s.scriptId(), s.name(), s.appId()));
        }
        resetItems(scriptBox, scriptMaster);
    }

    /** Заменяет элементы списка на master-список. */
    private static <T> void resetItems(JComboBox<T> box, List<T> master) {
        DefaultComboBoxModel<T> model = new DefaultComboBoxModel<>();
        for (T t : master) {
            model.addElement(t);
        }
        box.setModel(model);
    }

    /**
     * Поиск в выпадающем списке (версия 1.17): при вводе текста список фильтруется по подстроке.
     * Выбор выполняется стрелками или мышью, как обычно.
     */
    private static <T> void installSearch(JComboBox<T> box, List<T> master) {
        box.setEditable(true);
        JTextField field = (JTextField) box.getEditor().getEditorComponent();
        field.addKeyListener(new KeyAdapter() {
            @Override
            public void keyReleased(KeyEvent e) {
                int code = e.getKeyCode();
                if (code == KeyEvent.VK_UP || code == KeyEvent.VK_DOWN || code == KeyEvent.VK_ENTER
                        || code == KeyEvent.VK_ESCAPE || code == KeyEvent.VK_LEFT || code == KeyEvent.VK_RIGHT) {
                    return;
                }
                String typed = field.getText();
                String query = typed.trim().toLowerCase(Locale.ROOT);
                DefaultComboBoxModel<T> model = new DefaultComboBoxModel<>();
                for (T t : master) {
                    if (query.isEmpty() || t.toString().toLowerCase(Locale.ROOT).contains(query)) {
                        model.addElement(t);
                    }
                }
                box.setModel(model);
                field.setText(typed);
                box.showPopup();
            }
        });
    }

    /** Выбранный элемент: из списка или по введённому тексту (точное совпадение). */
    @SuppressWarnings("unchecked")
    private static <T> T picked(JComboBox<T> box, List<T> master) {
        Object o = box.getSelectedItem();
        if (o == null) {
            return null;
        }
        if (!(o instanceof String text)) {
            return (T) o;
        }
        for (T t : master) {
            if (t.toString().equalsIgnoreCase(text.trim())) {
                return t;
            }
        }
        return null;
    }
    private void onComboSelected() {
        int i = comboList.getSelectedIndex();
        if (i < 0) return;
        String id = comboModel.get(i).split(" {2}", 2)[0];
        try {
            store.find(id).ifPresent(c -> {
                currentId = c.comboId();
                nameField.setText(c.name());
                steps.clear();
                steps.addAll(c.steps());
                refreshSteps(-1);
            });
        } catch (IOException e) {
            status.setText("Ошибка чтения: " + e.getMessage());
        }
    }

    private void newCombo() {
        currentId = Combo.idFor(System.currentTimeMillis());
        nameField.setText("Новая комбинация");
        steps.clear();
        refreshSteps(-1);
        comboList.clearSelection();
        status.setText("Новая комбинация: добавьте шаги и сохраните");
    }

    private void deleteCombo() {
        int i = comboList.getSelectedIndex();
        if (i < 0) return;
        String id = comboModel.get(i).split(" {2}", 2)[0];
        if (JOptionPane.showConfirmDialog(frame, "Удалить комбинацию?", "Удаление",
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
            return;
        }
        try {
            store.delete(id);
            currentId = null;
            steps.clear();
            refreshSteps(-1);
            reloadCombos(null);
            status.setText("Комбинация удалена");
        } catch (IOException e) {
            status.setText("Не удалось удалить: " + e.getMessage());
        }
    }

    private void addStep() {
        int t = typeBox.getSelectedIndex();
        String type = TYPES[t];
        Combo.Step step = switch (type) {
            case "launch", "tray" -> {
                AppItem a = picked(appBox, appMaster);
                yield a == null ? null : new Combo.Step(type, a.appId(), null, null);
            }
            case "script" -> {
                // Окно не выбирается: сценарий записан для конкретного окна, программа берётся из него.
                ScriptItem s = picked(scriptBox, scriptMaster);
                yield s == null ? null : new Combo.Step(type, s.appId(), s.scriptId(), null);
            }
            default -> {
                try {
                    yield new Combo.Step(type, null, null, Integer.parseInt(delayField.getText().trim()));
                } catch (NumberFormatException e) {
                    status.setText("Пауза — целое число миллисекунд");
                    yield null;
                }
            }
        };
        if (step == null) {
            status.setText("Выберите программу или сценарий для шага");
            return;
        }
        steps.add(step);
        refreshSteps(steps.size() - 1);
    }

    private void moveStep(int delta) {
        int i = stepList.getSelectedIndex();
        int j = i + delta;
        if (i < 0 || j < 0 || j >= steps.size()) return;
        Combo.Step tmp = steps.get(i);
        steps.set(i, steps.get(j));
        steps.set(j, tmp);
        refreshSteps(j);
    }

    private void removeStep() {
        int i = stepList.getSelectedIndex();
        if (i < 0) return;
        steps.remove(i);
        refreshSteps(Math.min(i, steps.size() - 1));
    }

    private void refreshSteps(int select) {
        stepModel.clear();
        for (int i = 0; i < steps.size(); i++) {
            stepModel.addElement(label(i + 1, steps.get(i)));
        }
        if (select >= 0 && select < steps.size()) stepList.setSelectedIndex(select);
    }

    private String label(int n, Combo.Step s) {
        return switch (s.type()) {
            case "launch" -> n + ". Запустить программу: " + appName(s.appId());
            case "tray" -> n + ". Из трея: " + appName(s.appId());
            case "script" -> n + ". Сценарий «" + scriptName(s.scriptId()) + "»";
            default -> n + ". Пауза " + s.ms() + " мс";
        };
    }

    private String appName(String appId) {
        return apps.find(appId).map(AppRegistry.App::name).orElse(appId);
    }

    private String scriptName(String scriptId) {
        var s = scripts.find(scriptId);
        return s == null ? scriptId : s.name();
    }

    private Combo collect() {
        // Комбинация, которую ещё не сохраняли: идентификатор и название создаются при запуске или сохранении (версия 1.17).
        if (currentId == null) {
            currentId = Combo.idFor(System.currentTimeMillis());
        }
        String name = nameField.getText().trim();
        if (name.isEmpty()) {
            name = "Комбинация " + java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"));
            nameField.setText(name);
        }
        return new Combo(currentId, name, new ArrayList<>(steps));
    }

    private void saveCombo() {
        if (currentId == null) {
            newCombo();
        }
        Combo c = collect();
        List<String> errors = c.validate();
        if (!errors.isEmpty()) {
            status.setText("Ошибка: " + errors.get(0));
            return;
        }
        try {
            store.save(c);
            reloadCombos(c.comboId());
            status.setText("Сохранено: " + c.name());
        } catch (IOException e) {
            status.setText("Не удалось сохранить: " + e.getMessage());
        }
    }

    private void runCombo() {
        Combo c = collect();
        List<String> errors = c.validate();
        if (!errors.isEmpty()) {
            status.setText("Ошибка: " + errors.get(0));
            return;
        }
        if (runner.running() != null) {
            status.setText("Уже выполняется другая комбинация");
            return;
        }
        status.setText("Выполняется: " + c.name());
        Thread t = new Thread(() -> {
            try {
                boolean ok = runner.run(c);
                SwingUtilities.invokeLater(() -> status.setText((ok ? "Выполнено: " : "Завершено с пропусками: ") + c.name()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "pult-combo-run");
        t.setDaemon(true);
        t.start();
    }
}
