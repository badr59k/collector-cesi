package com.collector.annonces_service.image;

import java.util.Arrays;
import java.util.Objects;

/**
 * Image verifiee : format reconnu, dimensions raisonnables et decodage complet reussi.
 *
 * @param format format detecte par signature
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

    @Override
    public boolean equals(Object objet) {
        if (this == objet) {
            return true;
        }
        if (!(objet instanceof ImageValidee autre)) {
            return false;
        }
        return largeur == autre.largeur
                && hauteur == autre.hauteur
                && format == autre.format
                && Arrays.equals(contenu, autre.contenu);
    }

    @Override
    public int hashCode() {
        return Objects.hash(format, Arrays.hashCode(contenu), largeur, hauteur);
    }

    @Override
    public String toString() {
        return "ImageValidee[format=" + format
                + ", taille=" + contenu.length
                + ", largeur=" + largeur
                + ", hauteur=" + hauteur + "]";
    }
}