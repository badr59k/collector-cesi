package com.collector.annonces_service.service;

/** L'annonce a deja 5 photos (409). */
public class LimitePhotosAtteinteException extends RuntimeException {

    public LimitePhotosAtteinteException(long annonceId) {
        super("Limite de photos atteinte pour l'annonce " + annonceId);
    }
}
