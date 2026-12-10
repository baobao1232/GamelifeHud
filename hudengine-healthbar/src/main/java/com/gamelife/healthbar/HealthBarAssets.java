package com.gamelife.healthbar;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Enumeration;
import java.util.Locale;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;

/**
 * Merges KongHealthBar's pixel texture + font directly into GameLifeHUD's
 * single compiled pack. Never starts a second HTTP host or sends another pack.
 */
public final class HealthBarAssets {
    private static final String PNG = "assets/gamelifehealthbar/textures/font/healthbar.png";
    private static final String FONT = "assets/gamelifehealthbar/font/healthbar.json";

    private HealthBarAssets() {}

    public static void mergeInto(Path zip, Path data, int configuredFrames, int ascent, Logger logger)
            throws IOException {
        int frames = Math.max(1, Math.min(256, configuredFrames));
        Path custom = data.resolve("healthbar/healthbar.png");
        BufferedImage img;
        if (Files.exists(custom)) {
            img = ImageIO.read(custom.toFile());
            if (img == null) throw new IOException("Ảnh healthbar/healthbar.png không hợp lệ.");
        } else {
            img = createDefault(frames);
        }
        if (img.getWidth() % frames != 0)
            throw new IOException("Chiều rộng healthbar.png phải chia hết cho " + frames + " khung.");
        if (img.getHeight() < 1 || img.getWidth() / frames < 1)
            throw new IOException("Ảnh healthbar.png không đủ kích thước.");
        int correctedAscent = Math.max(0, Math.min(img.getHeight(), ascent));
        StringBuilder glyphs = new StringBuilder();
        for (int i = 0; i < frames; ++i) glyphs.append((char)(0xE000 + i));
        String font = "{\"providers\":[{\"type\":\"bitmap\",\"file\":\"gamelifehealthbar:font/healthbar.png\","
                + "\"ascent\":" + correctedAscent + ",\"height\":" + img.getHeight() + ","
                + "\"chars\":[\"" + glyphs + "\"]}]}";
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        if (!ImageIO.write(img, "png", png)) throw new IOException("Không thể tạo texture PNG.");

        Path temp = Files.createTempFile(zip.toAbsolutePath().getParent(), "kong-healthbar-", ".zip");
        try {
            try (ZipFile source = new ZipFile(zip.toFile());
                 ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(temp))) {
                Enumeration<? extends ZipEntry> entries = source.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (name.equals(PNG) || name.equals(FONT)) {
                        logger.warning("KongHealthBar đã thay thế tài nguyên trùng tên: " + name);
                        continue;
                    }
                    out.putNextEntry(new ZipEntry(name));
                    if (!entry.isDirectory()) {
                        try (var stream = source.getInputStream(entry)) { stream.transferTo(out); }
                    }
                    out.closeEntry();
                }
                out.putNextEntry(new ZipEntry(PNG));
                out.write(png.toByteArray());
                out.closeEntry();
                out.putNextEntry(new ZipEntry(FONT));
                out.write(font.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.closeEntry();
            }
            try {
                Files.move(temp, zip, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                Files.move(temp, zip, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static BufferedImage createDefault(int frames) {
        BufferedImage img = new BufferedImage(frames * 16, 8, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            for (int frame = 0; frame < frames; frame++) {
                int x = frame * 16;
                g.setColor(new Color(35, 35, 35, 220));
                g.fillRect(x, 1, 15, 6);
                g.setColor(new Color(10, 10, 10, 255));
                g.drawRect(x, 1, 14, 5);
                int fill = (int) Math.round(12 * (frame + 1) / (double) frames);
                g.setColor(frame < frames * .3 ? new Color(220, 55, 55)
                        : frame < frames * .6 ? new Color(230, 190, 45)
                        : new Color(65, 210, 75));
                g.fillRect(x + 2, 3, fill, 2);
            }
        } finally { g.dispose(); }
        return img;
    }
}
