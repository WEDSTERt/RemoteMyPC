package ru.pult.pc.pairing;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.ResourceBundle;
import javax.swing.ImageIcon;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.SwingConstants;
import javax.swing.WindowConstants;

/** Показ QR-кода сопряжения в окне. Тексты — из messages.properties. */
public final class PairingQrWindow {

    private static final int SIZE = 320;

    private final ResourceBundle messages;
    private JFrame frame;

    public PairingQrWindow(ResourceBundle messages) {
        this.messages = messages;
    }

    /** Рисует QR по URI и показывает окно. Повторный вызов обновляет содержимое. */
    public void show(String uri, String pairingCode) {
        BufferedImage qr = render(uri);
        javax.swing.SwingUtilities.invokeLater(() -> {
            if (frame == null) {
                frame = new JFrame(messages.getString("pairing.window.title"));
                frame.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
                frame.setLayout(new BorderLayout());
            }
            frame.getContentPane().removeAll();
            JLabel image = new JLabel(new ImageIcon(qr.getScaledInstance(SIZE, SIZE, Image.SCALE_SMOOTH)));
            image.setHorizontalAlignment(SwingConstants.CENTER);
            JLabel hint = new JLabel(
                    messages.getString("pairing.window.hint") + " " + pairingCode,
                    SwingConstants.CENTER);
            hint.setFont(hint.getFont().deriveFont(Font.PLAIN, 14f));
            frame.add(image, BorderLayout.CENTER);
            frame.add(hint, BorderLayout.SOUTH);
            frame.pack();
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
            frame.toFront();
        });
    }

    /** Скрывает окно (после успешного сопряжения или истечения срока). */
    public void hide() {
        javax.swing.SwingUtilities.invokeLater(() -> {
            if (frame != null) {
                frame.setVisible(false);
            }
        });
    }

    static BufferedImage render(String text) {
        try {
            Map<EncodeHintType, Object> hints = Map.of(
                    EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M,
                    EncodeHintType.MARGIN, 1);
            BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, SIZE, SIZE, hints);
            BufferedImage img = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
            for (int x = 0; x < SIZE; x++) {
                for (int y = 0; y < SIZE; y++) {
                    img.setRGB(x, y, matrix.get(x, y) ? Color.BLACK.getRGB() : Color.WHITE.getRGB());
                }
            }
            return img;
        } catch (Exception e) {
            throw new IllegalStateException("Не удалось нарисовать QR", e);
        }
    }
}
