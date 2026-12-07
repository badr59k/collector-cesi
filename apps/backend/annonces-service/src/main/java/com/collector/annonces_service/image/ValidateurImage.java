package com.collector.annonces_service.image;

import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;

/**
 * Verifie qu'un fichier est reellement une image JPEG, PNG ou WebP exploitable.
 *
 * <ol>
 *   <li>taille : au plus 5 Mo, fichier non vide ;</li>
 *   <li>format : detecte par signature binaire ; le type declare par le client doit correspondre
 *       (le nom et l'extension du fichier ne sont jamais utilises) ;</li>
 *   <li>dimensions : lues dans l'en-tete AVANT tout decodage, pour refuser les images dont la
 *       decompression consommerait trop de memoire ;</li>
 *   <li>decodage complet du flux, sous-echantillonne pour borner la memoire utilisee.</li>
 * </ol>
 */
@Component
public class ValidateurImage {

    /** 5 Mo (5 x 1024 x 1024 octets), comme spring.servlet.multipart.max-file-size=5MB. */
    public static final int TAILLE_MAX = 5 * 1024 * 1024;
    static final int COTE_MAX = 8000;
    static final long PIXELS_MAX = 40_000_000L;
    /** Taille cible du plus grand cote de l'image decodee en memoire pendant la verification. */
    private static final int COTE_VERIFICATION = 1024;

    /**
     * @param contenu      octets recus
     * @param typeDeclare  Content-Type de la partie multipart, fourni par le client
     */
    public ImageValidee valider(byte[] contenu, String typeDeclare) {
        if (contenu == null || contenu.length == 0) {
            throw new PhotoInvalideException("Le fichier est vide.");
        }
        if (contenu.length > TAILLE_MAX) {
            throw new PhotoTropVolumineuseException();
        }
        FormatImage format = FormatImage.detecter(contenu)
                .orElseThrow(() -> new FormatPhotoNonAccepteException("Formats acceptes : JPEG, PNG ou WebP."));
        if (typeDeclare == null || !format.typeMime().equalsIgnoreCase(typeDeclare.trim())) {
            throw new FormatPhotoNonAccepteException("Le type declare ne correspond pas au contenu du fichier.");
        }
        return decoder(format, contenu);
    }

    private ImageValidee decoder(FormatImage format, byte[] contenu) {
        ImageReader lecteur = lecteur(format);
        try (ImageInputStream flux = new MemoryCacheImageInputStream(new ByteArrayInputStream(contenu))) {
            lecteur.setInput(flux, true, true);
            int largeur = lecteur.getWidth(0);
            int hauteur = lecteur.getHeight(0);
            if (largeur <= 0 || hauteur <= 0 || largeur > COTE_MAX || hauteur > COTE_MAX
                    || (long) largeur * hauteur > PIXELS_MAX) {
                throw new PhotoInvalideException(
                        "Dimensions refusees : 8000 pixels par cote et 40 millions de pixels au maximum.");
            }
            ImageReadParam parametres = lecteur.getDefaultReadParam();
            int pas = Math.max(1, (Math.max(largeur, hauteur) + COTE_VERIFICATION - 1) / COTE_VERIFICATION);
            parametres.setSourceSubsampling(pas, pas, 0, 0);
            BufferedImage image = lecteur.read(0, parametres);
            if (image == null) {
                throw new PhotoInvalideException("Image illisible.");
            }
            return new ImageValidee(format, contenu, largeur, hauteur);
        } catch (IOException | RuntimeException e) {
            if (e instanceof PhotoInvalideException invalide) {
                throw invalide;
            }
            // Le message du decodeur n'est jamais renvoye au client.
            throw new PhotoInvalideException("Image corrompue ou illisible.");
        } finally {
            lecteur.dispose();
        }
    }

    /**
     * Lecteur du format detecte. Le lecteur WebP est instancie directement : il ne depend pas
     * de l'enregistrement automatique des plugins ImageIO, peu fiable dans un JAR Spring Boot.
     */
    private static ImageReader lecteur(FormatImage format) {
        if (format == FormatImage.WEBP) {
            return new WebPImageReaderSpi().createReaderInstance(null);
        }
        Iterator<ImageReader> lecteurs = ImageIO.getImageReadersByFormatName(format == FormatImage.JPEG ? "jpeg" : "png");
        if (!lecteurs.hasNext()) {
            throw new IllegalStateException("Aucun decodeur " + format + " disponible");
        }
        return lecteurs.next();
    }
}
