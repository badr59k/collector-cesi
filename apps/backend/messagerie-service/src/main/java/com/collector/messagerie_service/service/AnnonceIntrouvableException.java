package com.collector.messagerie_service.service;

/**
 * Annonce inexistante ou non publiee selon annonces-service : aucune conversation ne peut etre
 * ouverte. Meme reponse dans les deux cas, pour ne rien reveler d'une annonce non publiee.
 */
public class AnnonceIntrouvableException extends RuntimeException {

    public AnnonceIntrouvableException(long annonceId) {
        super("Annonce introuvable ou non publiee : " + annonceId);
    }
}
