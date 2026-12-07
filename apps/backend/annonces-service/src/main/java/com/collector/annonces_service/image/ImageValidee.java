package com.collector.annonces_service.image;

/**
 * Image verifiee : format reconnu, dimensions raisonnables et decodage complet reussi.
 *
 * @param format  format detecte par signature
 * @param contenu octets d'origine, stockes tels quels
 * @param largeur largeur en pixels
 * @param hauteur hauteur en pixels
 */
public record ImageValidee(FormatImage format, byte[] contenu, int largeur, int hauteur) {

    public ImageValidee {
        contenu = contenu.clone();
    }

    @Override
    public byte[] contenu() {
        return contenu.clone();
    }

    public int taille() {
        return contenu.length;
    }
}
