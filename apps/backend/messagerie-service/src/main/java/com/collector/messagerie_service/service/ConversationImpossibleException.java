package com.collector.messagerie_service.service;

/** Annonce publiee sans vendeur identifie (annonce historique) : aucun destinataire possible. */
public class ConversationImpossibleException extends RuntimeException {

    public ConversationImpossibleException(long annonceId) {
        super("Annonce sans vendeur : " + annonceId);
    }
}
