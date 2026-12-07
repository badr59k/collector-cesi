package com.collector.annonces_service.stockage;

import java.io.InputStream;

/**
 * Stockage objet des photos d'annonces (bucket prive). Les cles sont generees par le serveur
 * et ne sont jamais exposees par l'API.
 */
public interface StockagePhotos {

    /** Vrai si le stockage est configure ; sinon toute operation leve StockageIndisponibleException. */
    boolean disponible();

    /** Depose un objet ; ecrase un objet de meme cle (cles uniques et aleatoires en pratique). */
    void deposer(String cle, byte[] contenu, String typeMime);

    /**
     * Ouvre le contenu d'un objet. Le flux doit etre ferme par l'appelant.
     *
     * @throws ObjetIntrouvableException si l'objet n'existe pas
     */
    InputStream lire(String cle);

    /** Supprime un objet ; sans effet s'il n'existe pas (operation idempotente). */
    void supprimer(String cle);
}
