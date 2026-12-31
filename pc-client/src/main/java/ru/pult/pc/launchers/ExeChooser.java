package ru.pult.pc.launchers;

import ru.pult.pc.storage.AppRegistry;

import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Диалог выбора основного exe для игр Steam и Epic без exe (раздел 9.3a).
 * Список программ без exePath выбирается из реестра; сам exe — через стандартный диалог Windows.
 * Диалог работает только при интерактивной сессии пользователя.
 */
public final class ExeChooser {

    private ExeChooser() {
    }

    /** Программы без exePath, для которых можно выбрать exe. */
    public static List<AppRegistry.App> candidates(AppRegistry registry) {
        return registry.visible(true).stream()
                .filter(a -> a.exePath() == null)
                .filter(a -> a.source().equals("steam") || a.source().equals("epic"))
                .toList();
    }

    /**
     * Показывает выбор программы и файла. Возвращает выбранный путь exe, если пользователь
     * подтвердил выбор; иначе пусто.
     */
    public static Optional<Path> choose(AppRegistry.App app) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Выберите основной exe: " + app.name());
        chooser.setFileFilter(new FileNameExtensionFilter("Программы (*.exe)", "exe"));
        chooser.setAcceptAllFileFilterUsed(false);
        if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) {
            return Optional.empty();
        }
        File file = chooser.getSelectedFile();
        if (!file.getName().toLowerCase().endsWith(".exe") || !file.isFile()) {
            JOptionPane.showMessageDialog(null, "Нужен файл .exe", "Выбор exe", JOptionPane.WARNING_MESSAGE);
            return Optional.empty();
        }
        return Optional.of(file.toPath());
    }
}
