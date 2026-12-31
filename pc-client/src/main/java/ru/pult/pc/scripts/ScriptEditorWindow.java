package ru.pult.pc.scripts;

import com.fasterxml.jackson.databind.ObjectMapper;
import ru.pult.pc.input.Win32Input;
import ru.pult.pc.storage.AppRegistry;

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
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Редактор сценариев (этап 6, Swing как окно QR): шаги редактируются формой,
 * координаты захватываются курсором, сценарий сохраняется без правки JSON.
 */
public final class ScriptEditorWindow {

    private static final String NEW_SCRIPT = "— новый сценарий —";
    private static final int CAPTURE_DELAY_SEC = 3;

    private static final Map<String, String> FIELD_LABELS = new LinkedHashMap<>();
    static {
        FIELD_LABELS.put("process", "Процесс (exe без .exe)");
        FIELD_LABELS.put("title", "Заголовок окна (часть)");
        FIELD_LABELS.put("timeoutMs", "Таймаут, мс");
        FIELD_LABELS.put("x", "X, % окна");
        FIELD_LABELS.put("y", "Y, % окна");
        FIELD_LABELS.put("button", "Кнопка (left / right / middle)");
        FIELD_LABELS.put("count", "Количество щелчков");
        FIELD_LABELS.put("keys", "Клавиши (например ctrl+s, enter)");
        FIELD_LABELS.put("value", "Текст");
        FIELD_LABELS.put("ms", "Пауза, мс");
        FIELD_LABELS.put("color", "Цвет точки (#RRGGBB)");
        FIELD_LABELS.put("tolerance", "Допуск цвета, 0–255");
    }

    private final ObjectMapper mapper;
    private final ScriptStore scripts;
    private final AppRegistry apps;
    private final ScriptRunner runner;
    private final WindowLauncher launcher;

    private final JFrame frame = new JFrame("Редактор сценариев");
    private final JComboBox<String> scriptBox = new JComboBox<>();
    private final JTextField idField = new JTextField(16);
    private final JTextField nameField = new JTextField(20);
    private final JComboBox<AppItem> appBox = new JComboBox<>();
    private final DefaultListModel<String> stepModel = new DefaultListModel<>();
    private final JList<String> stepList = new JList<>(stepModel);
    private final JComboBox<String> newTypeBox = new JComboBox<>();
    private final JComboBox<String> typeBox = new JComboBox<>();
    private final Map<String, JTextField> fieldBoxes = new LinkedHashMap<>();
    private final JLabel hint = new JLabel(" ");
    private final JLabel status = new JLabel(" ");
    private final JButton captureButton = new JButton("Захватить координаты (3 с)");

    private ScriptDraft draft = ScriptDraft.empty();
    private boolean updatingForm;

    /** Элемент выбора программы. */
    record AppItem(String appId, String name) {
        @Override
        public String toString() {
            return name + " (" + appId + ")";
        }
    }

    public ScriptEditorWindow(ObjectMapper mapper, ScriptStore scripts, AppRegistry apps,
                              ScriptRunner runner, WindowLauncher launcher) {
        this.mapper = mapper;
        this.scripts = scripts;
        this.apps = apps;
        this.runner = runner;
        this.launcher = launcher;
        build();
        reloadScriptBox(null);
    }

    /** Открывает окно редактора (вызывается из трея). */
    public static void open(ObjectMapper mapper, ScriptStore scripts, AppRegistry apps,
                            ScriptRunner runner, WindowLauncher launcher) {
        SwingUtilities.invokeLater(() -> new ScriptEditorWindow(mapper, scripts, apps, runner, launcher).show());
    }

    /** Открыть редактор на сценарии в фоне (после записи). Один экземпляр на приложение. */
    private static ScriptEditorWindow instance;

    public static void openScriptInBackground(ObjectMapper mapper, ScriptStore scripts, AppRegistry apps,
                                              ScriptRunner runner, WindowLauncher launcher, String scriptId) {
        SwingUtilities.invokeLater(() -> {
            if (instance == null || !instance.frame.isDisplayable()) {
                instance = new ScriptEditorWindow(mapper, scripts, apps, runner, launcher);
            }
            instance.openInBackground(scriptId);
        });
    }

    void show() {
        frame.setVisible(true);
    }

    /**
     * Открывает редактор на сценарии, не забирая фокус у активной программы (версия 1.16):
     * окно показывается свёрнутым, пользователь разворачивает его сам.
     */
    void openInBackground(String scriptId) {
        reloadAppBox();
        reloadScriptBox(scriptId);
        frame.setState(java.awt.Frame.ICONIFIED);
        frame.setVisible(true);
        frame.setState(java.awt.Frame.ICONIFIED);
    }

    private void build() {
        for (String type : ScriptDraft.TYPES) {
            newTypeBox.addItem(ScriptDraft.typeLabel(type));
            typeBox.addItem(ScriptDraft.typeLabel(type));
        }
        for (Map.Entry<String, String> f : FIELD_LABELS.entrySet()) {
            fieldBoxes.put(f.getKey(), new JTextField(24));
        }

        JPanel top = new JPanel(new java.awt.GridLayout(4, 2, 6, 4));
        top.add(new JLabel("Сценарий:"));
        top.add(scriptBox);
        top.add(new JLabel("Идентификатор (латиница, дефис):"));
        top.add(idField);
        top.add(new JLabel("Название:"));
        top.add(nameField);
        top.add(new JLabel("Программа:"));
        top.add(appBox);
        scriptBox.addActionListener(e -> {
            if (!updatingForm) {
                onScriptChosen();
            }
        });
        reloadAppBox();

        stepList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        stepList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                onStepSelected();
            }
        });
        JPanel stepButtons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        stepButtons.add(button("Вверх", () -> moveStep(-1)));
        stepButtons.add(button("Вниз", () -> moveStep(1)));
        stepButtons.add(button("Удалить", this::removeStep));
        stepButtons.add(newTypeBox);
        stepButtons.add(button("Добавить шаг", this::addStep));
        JPanel left = new JPanel(new BorderLayout(4, 4));
        left.add(new JScrollPane(stepList), BorderLayout.CENTER);
        left.add(stepButtons, BorderLayout.SOUTH);

        JPanel form = new JPanel(new GridLayout(fieldBoxes.size() + 3, 2, 6, 4));
        form.add(new JLabel("Тип шага:"));
        form.add(typeBox);
        typeBox.addActionListener(e -> {
            if (!updatingForm && stepList.getSelectedIndex() >= 0) {
                commitFields();
                draft.changeType(stepList.getSelectedIndex(), typeOf(typeBox.getSelectedIndex()));
                refreshSteps(stepList.getSelectedIndex());
            }
        });
        for (Map.Entry<String, String> f : FIELD_LABELS.entrySet()) {
            form.add(new JLabel(f.getValue() + ":"));
            form.add(fieldBoxes.get(f.getKey()));
        }
        form.add(new JLabel(""));
        form.add(captureButton);
        captureButton.addActionListener(e -> startCapture());
        JPanel right = new JPanel(new BorderLayout(4, 4));
        right.add(form, BorderLayout.NORTH);
        right.add(hint, BorderLayout.CENTER);

        JPanel center = new JPanel(new GridLayout(1, 2, 8, 0));
        center.add(left);
        center.add(right);

        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.LEFT));
        bottom.add(button("Проверить", this::validateDraft));
        bottom.add(button("Сохранить", this::saveDraft));
        bottom.add(button("Пробный запуск", this::trialRun));
        bottom.add(button("Открыть папку", this::openFolder));
        bottom.add(button("Удалить сценарий", this::deleteScript));
        bottom.add(button("Удалить все записи", this::deleteAllRecordings));

        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(javax.swing.BorderFactory.createEmptyBorder(8, 8, 8, 8));
        root.add(top, BorderLayout.NORTH);
        root.add(center, BorderLayout.CENTER);
        JPanel south = new JPanel(new BorderLayout());
        south.add(bottom, BorderLayout.NORTH);
        south.add(status, BorderLayout.SOUTH);
        root.add(south, BorderLayout.SOUTH);

        frame.setContentPane(root);
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.setSize(980, 640);
        frame.setLocationRelativeTo(null);
    }

    private static JButton button(String text, Runnable action) {
        JButton b = new JButton(text);
        b.addActionListener(e -> action.run());
        return b;
    }

    private void reloadAppBox() {
        appBox.removeAllItems();
        // Все программы, включая скрытые: скрытие касается списка программ телефона, не выбора для сценария (версия 1.16).
        for (AppRegistry.App app : apps.visible(true)) {
            appBox.addItem(new AppItem(app.appId(), ru.pult.pc.storage.AppSources.withSource(app)));
        }
    }

    private void reloadScriptBox(String selectId) {
        updatingForm = true;
        try {
            scriptBox.removeAllItems();
            scriptBox.addItem(NEW_SCRIPT);
            for (Script s : scripts.all(null)) {
                scriptBox.addItem(s.scriptId());
            }
            if (selectId != null) {
                scriptBox.setSelectedItem(selectId);
            } else {
                scriptBox.setSelectedIndex(0);
            }
        } finally {
            updatingForm = false;
        }
        loadSelectedScript();
    }

    private void onScriptChosen() {
        commitFields();
        loadSelectedScript();
    }

    private void loadSelectedScript() {
        reloadAppBox();
        String chosen = (String) scriptBox.getSelectedItem();
        if (chosen == null || NEW_SCRIPT.equals(chosen)) {
            draft = ScriptDraft.empty();
            idField.setText("");
            nameField.setText("");
            selectApp(null);
        } else {
            Script script = scripts.find(chosen);
            if (script == null) {
                status.setText("Сценарий не найден: " + chosen);
                return;
            }
            draft = ScriptDraft.from(script);
            idField.setText(script.scriptId());
            nameField.setText(script.name());
            selectApp(script.appId());
        }
        refreshSteps(-1);
        status.setText(" ");
    }

    private void selectApp(String appId) {
        for (int i = 0; i < appBox.getItemCount(); i++) {
            if (appBox.getItemAt(i).appId().equals(appId)) {
                appBox.setSelectedIndex(i);
                return;
            }
        }
    }

    private void refreshSteps(int select) {
        stepModel.clear();
        for (int i = 0; i < draft.size(); i++) {
            stepModel.addElement(draft.label(i));
        }
        if (select >= 0 && select < draft.size()) {
            stepList.setSelectedIndex(select);
        } else {
            onStepSelected();
        }
    }

    private void onStepSelected() {
        int i = stepList.getSelectedIndex();
        updatingForm = true;
        try {
            if (i < 0) {
                typeBox.setSelectedIndex(-1);
                for (JTextField f : fieldBoxes.values()) {
                    f.setText("");
                    f.setEnabled(false);
                }
                captureButton.setEnabled(false);
                hint.setText("Выберите шаг или добавьте новый");
                return;
            }
            String type = draft.typeAt(i);
            typeBox.setSelectedIndex(ScriptDraft.TYPES.indexOf(type));
            List<String> relevant = ScriptDraft.fieldsFor(type);
            for (Map.Entry<String, JTextField> e : fieldBoxes.entrySet()) {
                e.getValue().setText(draft.get(i, e.getKey()));
                e.getValue().setEnabled(relevant.contains(e.getKey()));
            }
            captureButton.setEnabled(relevant.contains("x") && relevant.contains("y"));
            hint.setText(hintFor(type));
        } finally {
            updatingForm = false;
        }
    }

    private static String hintFor(String type) {
        return switch (type) {
            case "wait_window" -> "Шаг ждёт окно по процессу и/или заголовку. Остальные шаги работают с ним.";
            case "mouse_move", "click" -> "Координаты в процентах окна: 0 — левый/верхний край, 100 — правый/нижний. Нажмите «Захватить» и наведите курсор на точку в окне программы.";
            case "wait_pixel" -> "Ждёт, пока точка окна станет нужного цвета. Координаты захватываются так же.";
            default -> " ";
        };
    }

    /** Переносит значения формы в черновик для выбранного шага. */
    private void commitFields() {
        int i = stepList.getSelectedIndex();
        if (updatingForm || i < 0 || i >= draft.size()) {
            return;
        }
        for (Map.Entry<String, JTextField> e : fieldBoxes.entrySet()) {
            if (e.getValue().isEnabled()) {
                draft.set(i, e.getKey(), e.getValue().getText());
            }
        }
    }

    private String typeOf(int labelIndex) {
        return ScriptDraft.TYPES.get(labelIndex);
    }

    private void addStep() {
        commitFields();
        int i = draft.add(typeOf(newTypeBox.getSelectedIndex()));
        refreshSteps(i);
    }

    private void removeStep() {
        int i = stepList.getSelectedIndex();
        if (i < 0) {
            return;
        }
        draft.remove(i);
        refreshSteps(Math.min(i, draft.size() - 1));
    }

    private void moveStep(int delta) {
        commitFields();
        int i = stepList.getSelectedIndex();
        if (i < 0) {
            return;
        }
        if (draft.move(i, delta)) {
            refreshSteps(i + delta);
        }
    }

    /** Сбор черновика из формы, проверка и вывод ошибок. Возвращает true, если ошибок нет. */
    private boolean collect() {
        commitFields();
        draft.setScriptId(idField.getText());
        draft.setName(nameField.getText());
        AppItem app = (AppItem) appBox.getSelectedItem();
        draft.setAppId(app == null ? "" : app.appId());
        List<String> errors = draft.validate(mapper);
        if (errors.isEmpty()) {
            status.setText("Ошибок нет");
            return true;
        }
        status.setText("Ошибок: " + errors.size() + " — " + errors.get(0));
        JOptionPane.showMessageDialog(frame, String.join("\n", errors), "Проверка сценария", JOptionPane.WARNING_MESSAGE);
        return false;
    }

    private void validateDraft() {
        if (collect()) {
            JOptionPane.showMessageDialog(frame, "Сценарий корректен", "Проверка сценария", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private void saveDraft() {
        if (!collect()) {
            return;
        }
        try {
            scripts.save(draft.fileName(), draft.toJson(mapper));
            status.setText("Сохранено: " + draft.scriptId());
            reloadScriptBox(draft.scriptId());
        } catch (IOException e) {
            status.setText("Не удалось сохранить: " + e.getMessage());
        }
    }

    private void trialRun() {
        if (!collect()) {
            return;
        }
        try {
            Script script = Script.parse(mapper, mapper.writeValueAsString(draft.toJson(mapper)));
            Optional<String> runId = runner.start(script, launcher);
            status.setText(runId.isPresent()
                    ? "Пробный запуск начат: смотрите журнал на ПК"
                    : "Уже выполняется другой сценарий");
        } catch (Exception e) {
            status.setText("Пробный запуск не удался: " + e.getMessage());
        }
    }

    /** Удаление выбранного сценария после подтверждения (версия 1.16). */
    private void deleteScript() {
        String chosen = (String) scriptBox.getSelectedItem();
        if (chosen == null || NEW_SCRIPT.equals(chosen)) {
            status.setText("Сначала выберите сохранённый сценарий");
            return;
        }
        int answer = JOptionPane.showConfirmDialog(frame, "Удалить сценарий «" + chosen + "»?",
                "Удаление сценария", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (answer != JOptionPane.YES_OPTION) {
            return;
        }
        try {
            scripts.delete(chosen);
            status.setText("Удалён: " + chosen);
            reloadScriptBox(null);
        } catch (IOException e) {
            status.setText("Не удалось удалить: " + e.getMessage());
        }
    }
    /** Удаляет все записанные сценарии (id rec-…) после подтверждения. Сценарии, созданные вручную, не трогаются. */
    private void deleteAllRecordings() {
        java.util.List<String> recorded = new java.util.ArrayList<>();
        for (Script s : scripts.all(null)) {
            if (s.scriptId().startsWith("rec-")) {
                recorded.add(s.scriptId());
            }
        }
        if (recorded.isEmpty()) {
            status.setText("Записанных сценариев нет");
            return;
        }
        int answer = JOptionPane.showConfirmDialog(frame,
                "Удалить все записанные сценарии (" + recorded.size() + " шт.)?\nСценарии, созданные вручную, останутся.",
                "Удаление записей", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (answer != JOptionPane.YES_OPTION) {
            return;
        }
        int deleted = 0;
        try {
            for (String id : recorded) {
                scripts.delete(id);
                deleted++;
            }
            status.setText("Удалено записей: " + deleted);
            reloadScriptBox(null);
        } catch (IOException e) {
            status.setText("Удалено " + deleted + " из " + recorded.size() + ": " + e.getMessage());
            reloadScriptBox(null);
        }
    }
    private void openFolder() {
        try {
            Desktop.getDesktop().open(scripts.directory().toFile());
        } catch (Exception e) {
            status.setText("Не удалось открыть папку: " + e.getMessage());
        }
    }

    /** Захват координат: через 3 секунды берётся позиция курсора в окне шага wait_window. */
    private void startCapture() {
        commitFields();
        int i = stepList.getSelectedIndex();
        if (i < 0) {
            return;
        }
        captureButton.setEnabled(false);
        int[] left = {CAPTURE_DELAY_SEC};
        Timer timer = new Timer(1000, null);
        timer.addActionListener(e -> {
            left[0]--;
            if (left[0] > 0) {
                status.setText("Наведите курсор на точку окна: " + left[0] + " с");
                return;
            }
            timer.stop();
            finishCapture(i);
        });
        status.setText("Наведите курсор на точку окна: " + left[0] + " с");
        timer.start();
    }

    private void finishCapture(int stepIndex) {
        captureButton.setEnabled(true);
        Optional<WindowTarget.Found> target = targetFor(stepIndex);
        if (target.isEmpty()) {
            status.setText("Окно не найдено: добавьте шаг «Ждать окно» перед этим шагом и откройте программу");
            return;
        }
        double[] p = Win32Input.cursorPercent(target.get().handle());
        if (p == null) {
            status.setText("Курсор вне окна программы: повторите захват");
            return;
        }
        draft.set(stepIndex, "x", String.valueOf(p[0]));
        draft.set(stepIndex, "y", String.valueOf(p[1]));
        onStepSelected();
        status.setText("Захвачено: x=" + p[0] + "%, y=" + p[1] + "%");
    }

    /** Окно для захвата: по ближайшему шагу wait_window до выбранного шага. */
    private Optional<WindowTarget.Found> targetFor(int stepIndex) {
        String process = null;
        String title = null;
        for (int i = 0; i <= stepIndex; i++) {
            if ("wait_window".equals(draft.typeAt(i))) {
                process = blankToNull(draft.get(i, "process"));
                title = blankToNull(draft.get(i, "title"));
            }
        }
        if (process == null && title == null) {
            return Optional.empty();
        }
        return WindowTarget.find(process, title);
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v;
    }
}