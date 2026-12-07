package com.collector.annonces_service.image;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Base64;

/** Images reelles pour les tests : JPEG et PNG generes, WebP minimaux de reference. */
public final class ImagesDeTest {

    /** WebP 1 x 1 sans perte (VP8L). */
    public static final byte[] WEBP_SANS_PERTE =
            Base64.getDecoder().decode("UklGRhoAAABXRUJQVlA4TA0AAAAvAAAAEAcQERGIiP4HAA==");
    /** WebP 1 x 1 avec perte (VP8). */
    public static final byte[] WEBP_AVEC_PERTE =
            Base64.getDecoder().decode("UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA");
    /** WebP 1 x 1 avec canal alpha (VP8X). */
    public static final byte[] WEBP_ALPHA = Base64.getDecoder().decode(
            "UklGRkoAAABXRUJQVlA4WAoAAAAQAAAAAAAAAAAAQUxQSAwAAAARBxAR/Q9ERP8DAABWUDggGAAAABQBAJ0BKgEAAQAAAP4AAA3AAP7mtQAAAA==");

    private ImagesDeTest() {
    }

    public static byte[] jpeg(int largeur, int hauteur) {
        return ecrire("jpg", new BufferedImage(largeur, hauteur, BufferedImage.TYPE_INT_RGB));
    }

    public static byte[] png(int largeur, int hauteur) {
        return ecrire("png", new BufferedImage(largeur, hauteur, BufferedImage.TYPE_INT_ARGB));
    }

    /** PNG noir et blanc : grandes dimensions avec tres peu de memoire et d'octets. */
    public static byte[] pngBinaire(int largeur, int hauteur) {
        return ecrire("png", new BufferedImage(largeur, hauteur, BufferedImage.TYPE_BYTE_BINARY));
    }

    private static byte[] ecrire(String format, BufferedImage image) {
        for (int x = 0; x < Math.min(image.getWidth(), 50); x++) {
            image.setRGB(x, 0, 0xFF3366);
        }
        ByteArrayOutputStream sortie = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(image, format, sortie)) {
                throw new IllegalStateException("Aucun encodeur " + format);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return sortie.toByteArray();
    }
}
