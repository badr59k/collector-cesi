package com.collector.messagerie_service.service;

/** Un vendeur ne peut pas ouvrir de conversation sur sa propre annonce (se contacter soi-meme). */
public class ContactInterditException extends RuntimeException {

    public ContactInterditException(long annonceId) {
        super("Contact de son propre vendeur interdit pour l'annonce " + annonceId);
    }
}
