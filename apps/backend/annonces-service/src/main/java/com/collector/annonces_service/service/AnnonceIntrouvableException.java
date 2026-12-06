package com.collector.annonces_service.service;

/** Aucune annonce ne correspond a l'identifiant demande. */
public class AnnonceIntrouvableException extends RuntimeException {

    public AnnonceIntrouvableException(long id) {
        super("Annonce introuvable : " + id);
    }
}
