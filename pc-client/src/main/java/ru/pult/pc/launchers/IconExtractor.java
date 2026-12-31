package ru.pult.pc.launchers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Иконки программ для apps.icon (docs/protocol.md, раздел 4.4).
 * Иконка — PNG 128×128. iconHash — ключ иконки (версия 1.12): хеш от пути exe, размера и времени изменения.
 * Тот же ключ отдаётся в apps.list и apps.icon, поэтому телефон не запрашивает иконку повторно.
 * PNG кэшируется в %APPDATA%\Pult\icons: PowerShell-извлечение выполняется один раз на программу.
 * Если иконку извлечь не удалось — возвращается стандартная (iconHash = "default").
 */
public final class IconExtractor {

    public static final String DEFAULT_HASH = "default";

    /** Иконка: PNG в base64, ключ. */
    public record Icon(String iconHash, String pngBase64) {
    }

    private IconExtractor() {
    }

    /** Каталог кэша PNG иконок. */
    public static Path cacheDir() {
        String appData = System.getenv("APPDATA");
        Path base = appData != null ? Path.of(appData) : Path.of(System.getProperty("user.home"), ".pult");
        return base.resolve("Pult").resolve("icons");
    }

    /**
     * Ключ иконки: первые 16 hex-символов sha256 от абсолютного пути, размера и времени изменения exe.
     * Файл целиком не читается, PowerShell не запускается. Нет exe — DEFAULT_HASH.
     */
    public static String keyFor(Path exe) {
        if (exe == null || !Files.isRegularFile(exe)) {
            return DEFAULT_HASH;
        }
        try {
            String source = exe.toAbsolutePath() + "|" + Files.size(exe) + "|"
                    + Files.getLastModifiedTime(exe).toMillis();
            return hashOf(source.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            return DEFAULT_HASH;
        }
    }

    /**
     * Иконка программы с ключом keyFor(exe). Сначала дисковый кэш; если его нет — извлечение
     * через PowerShell и сохранение. Пусто, если exe не существует или иконки нет.
     */
    public static Optional<Icon> fromExeCached(Path exe) {
        if (exe == null || !Files.isRegularFile(exe)) {
            return Optional.empty();
        }
        String key = keyFor(exe);
        Path cached = cacheDir().resolve(key + ".png");
        try {
            if (Files.isRegularFile(cached)) {
                return Optional.of(new Icon(key, Base64.getEncoder().encodeToString(Files.readAllBytes(cached))));
            }
        } catch (IOException e) {
            // Битый кэш: извлечём заново ниже.
        }
        Optional<byte[]> png = extractPng(exe);
        if (png.isEmpty()) {
            return Optional.empty();
        }
        try {
            Files.createDirectories(cacheDir());
            Files.write(cached, png.get());
        } catch (IOException e) {
            // Кэш не записан: иконка всё равно отдаётся, при следующем запросе извлечём снова.
        }
        return Optional.of(new Icon(key, Base64.getEncoder().encodeToString(png.get())));
    }

    /** Извлечение PNG 128×128 через PowerShell. Пусто, если иконки нет. */
    static Optional<byte[]> extractPng(Path exe) {
        try {
            Path png = Files.createTempFile("pult-icon-", ".png");
            try {
                String script = buildScript(exe, png);
                // Скрипт передаётся в base64: кавычки и переводы строк в командной строке Windows ломаются.
                String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
                Process process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded)
                        .redirectErrorStream(true)
                        .start();
                process.getInputStream().readAllBytes();
                if (!process.waitFor(20, TimeUnit.SECONDS) || process.exitValue() != 0) {
                    return Optional.empty();
                }
                byte[] bytes = Files.readAllBytes(png);
                return bytes.length == 0 ? Optional.empty() : Optional.of(bytes);
            } finally {
                Files.deleteIfExists(png);
            }
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return Optional.empty();
        }
    }

    /**
     * PowerShell-скрипт: берёт крупнейшую иконку (SHIL_JUMBO, 256×256) через системный список
     * и масштабирует до 128×128 с высоким качеством. Прежний ExtractAssociatedIcon отдавал
     * только 32×32, из-за чего иконки были размытыми.
     */
    static String buildScript(Path exe, Path png) {
        String exeArg = exe.toAbsolutePath().toString().replace("'", "''");
        String pngArg = png.toAbsolutePath().toString().replace("'", "''");
        return "Add-Type -AssemblyName System.Drawing;"
                + "$code = @'\n" + JUMBO_CODE + "\n'@;"
                + "Add-Type -TypeDefinition $code -ErrorAction Stop;"
                + "$h = [PultJumbo]::HIconFor('" + exeArg + "');"
                + "if ($h -eq [IntPtr]::Zero) { exit 2 };"
                + "$full = [System.Drawing.Icon]::FromHandle($h).ToBitmap();"
                + "$minX = $full.Width; $minY = $full.Height; $maxX = -1; $maxY = -1;"
                + "for ($y = 0; $y -lt $full.Height; $y++) { for ($x = 0; $x -lt $full.Width; $x++) {"
                + " if ($full.GetPixel($x, $y).A -gt 20) { if ($x -lt $minX) { $minX = $x }; if ($x -gt $maxX) { $maxX = $x }; if ($y -lt $minY) { $minY = $y }; if ($y -gt $maxY) { $maxY = $y } } } };"
                + "if ($maxX -ge $minX -and $maxY -ge $minY) {"
                + " $src = $full.Clone([System.Drawing.Rectangle]::FromLTRB($minX, $minY, $maxX + 1, $maxY + 1), $full.PixelFormat)"
                + "} else { $src = $full };"
                + "$dst = New-Object System.Drawing.Bitmap 128,128;"
                + "$g = [System.Drawing.Graphics]::FromImage($dst);"
                + "$g.InterpolationMode = 'HighQualityBicubic';"
                + "$g.SmoothingMode = 'HighQuality';"
                + "$g.PixelOffsetMode = 'HighQuality';"
                + "$g.Clear([System.Drawing.Color]::Transparent);"
                + "$g.DrawImage($src, 0, 0, 128, 128);"
                + "$dst.Save('" + pngArg + "', [System.Drawing.Imaging.ImageFormat]::Png);"
                + "[PultJumbo]::DestroyIcon($h) | Out-Null;";
    }

    /** C#-код для SHGetImageList(SHIL_JUMBO). Компилируется внутри PowerShell. */
    static final String JUMBO_CODE = """
            using System;
            using System.Runtime.InteropServices;
            public static class PultJumbo {
              [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
              public struct SHFILEINFO { public IntPtr hIcon; public int iIcon; public uint dwAttributes;
                [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 260)] public string szDisplayName;
                [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 80)] public string szTypeName; }
              [DllImport("shell32.dll")] public static extern IntPtr SHGetFileInfo(string path, uint attr, ref SHFILEINFO info, uint size, uint flags);
              [DllImport("shell32.dll")] public static extern int SHGetImageList(int iImageList, ref Guid riid, out IntPtr ppv);
              [DllImport("comctl32.dll")] public static extern IntPtr ImageList_GetIcon(IntPtr himl, int i, int flags);
              [DllImport("user32.dll")] public static extern bool DestroyIcon(IntPtr h);
              public static IntPtr HIconFor(string path) {
                SHFILEINFO info = new SHFILEINFO();
                SHGetFileInfo(path, 0, ref info, (uint)Marshal.SizeOf(info), 0x4000);
                Guid iid = new Guid("46EB5926-582E-4017-9FDF-E8998DAA0950");
                IntPtr list;
                SHGetImageList(4, ref iid, out list);
                return ImageList_GetIcon(list, info.iIcon, 0);
              }
            }
            """;

    /** Стандартная иконка-заглушка: синий круг с буквой «П», PNG 128×128. */
    public static Icon defaultIcon() {
        try (var in = IconExtractor.class.getResourceAsStream("/default-icon.png")) {
            if (in == null) {
                throw new IllegalStateException("Ресурс default-icon.png не найден");
            }
            byte[] bytes = in.readAllBytes();
            return new Icon(DEFAULT_HASH, Base64.getEncoder().encodeToString(bytes));
        } catch (IOException e) {
            throw new IllegalStateException("Не удалось прочитать стандартную иконку", e);
        }
    }

    /** sha256 от байтов, первые 16 hex-символов. */
    public static String hashOf(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            return HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 недоступен", e);
        }
    }
}
