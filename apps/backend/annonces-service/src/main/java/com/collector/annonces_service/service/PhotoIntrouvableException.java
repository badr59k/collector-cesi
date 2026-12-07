package com.collector.annonces_service.service;

/** Photo inexistante, d'une autre annonce, ou non visible par l'appelant (404). */
public class PhotoIntrouvableException extends RuntimeException {

    public PhotoIntrouvableException(long id) {
        super("Photo introuvable : " + id);
    }
}
