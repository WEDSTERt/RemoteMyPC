package ru.pult.pc.storage;

/** Понятные названия источников программ (версия 1.17): в меню ПК и в приложении одинаково. */
public final class AppSources {

    private AppSources() {
    }

    public static String label(String source) {
        if (source == null) return "";
        return switch (source) {
            case "steam" -> "Steam";
            case "store" -> "Магазин";
            case "startmenu" -> "Меню Пуск";
            case "epic" -> "Epic";
            case "ubisoft" -> "Ubisoft";
            case "gog" -> "GOG";
            case "window" -> "Окно";
            case "manual" -> "Трей";
            default -> source;
        };
    }

    /** Название программы с источником: «Black Desert · Steam». */
    public static String withSource(AppRegistry.App app) {
        return app.name() + " · " + label(app.source());
    }
}