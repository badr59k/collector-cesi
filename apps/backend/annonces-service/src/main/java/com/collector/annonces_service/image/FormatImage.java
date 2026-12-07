package com.collector.annonces_service.image;

import java.util.Arrays;
import java.util.Optional;

/** Formats d'image acceptes, reconnus par leur signature binaire (jamais par le nom de fichier). */
public enum FormatImage {
    JPEG("image/jpeg", "jpg"),
    PNG("image/png", "png"),
    WEBP("image/webp", "webp");

    private static final byte[] SIGNATURE_PNG = {
        (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    private final String typeMime;
    private final String extension;

    FormatImage(String typeMime, String extension) {
        this.typeMime = typeMime;
        this.extension = extension;
    }

    public String typeMime() {
        return typeMime;
    }

    public String extension() {
        return extension;
    }

    /** Format correspondant a un type MIME stocke (valeurs controlees par la base). */
    public static Optional<FormatImage> depuisTypeMime(String typeMime) {
        return Arrays.stream(values()).filter(format -> format.typeMime.equals(typeMime)).findFirst();
    }

    /** Format detecte d'apres les premiers octets du fichier. */
    public static Optional<FormatImage> detecter(byte[] contenu) {
        if (commencePar(contenu, new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF})) {
            return Optional.of(JPEG);
        }
        if (commencePar(contenu, SIGNATURE_PNG)) {
            return Optional.of(PNG);
        }
        // RIFF....WEBP : en-tete du conteneur RIFF, taille sur 4 octets, puis "WEBP".
        if (contenu.length >= 12 && contenu[0] == 'R' && contenu[1] == 'I' && contenu[2] == 'F'
                && contenu[3] == 'F' && contenu[8] == 'W' && contenu[9] == 'E' && contenu[10] == 'B'
                && contenu[11] == 'P') {
            return Optional.of(WEBP);
        }
        return Optional.empty();
    }

    private static boolean commencePar(byte[] contenu, byte[] signature) {
        if (contenu.length < signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if (contenu[i] != signature[i]) {
                return false;
            }
        }
        return true;
    }
}
