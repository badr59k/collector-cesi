package com.collector.messagerie_service.annonce;

/**
 * annonces-service ne peut pas confirmer l'etat d'une annonce : l'operation est refusee (echec
 * ferme). Le message est technique, journalise, et jamais renvoye au client.
 */
public class AnnoncesIndisponiblesException extends RuntimeException {

    public AnnoncesIndisponiblesException(String message) {
        super(message);
    }

    public AnnoncesIndisponiblesException(String message, Throwable cause) {
        super(message, cause);
    }
}
