package com.collector.annonces_service.stockage;

import java.io.InputStream;

/**
 * Stockage utilise quand aucun identifiant S3 n'est configure : l'application demarre et les
 * autres routes fonctionnent, mais toute operation sur les photos echoue proprement (503).
 */
public class StockagePhotosIndisponible implements StockagePhotos {

    private static final String MESSAGE = "Stockage des photos non configure";

    @Override
    public boolean disponible() {
        return false;
    }

    @Override
    public void deposer(String cle, byte[] contenu, String typeMime) {
        throw new StockageIndisponibleException(MESSAGE);
    }

    @Override
    public InputStream lire(String cle) {
        throw new StockageIndisponibleException(MESSAGE);
    }

    @Override
    public void supprimer(String cle) {
        throw new StockageIndisponibleException(MESSAGE);
    }
}
