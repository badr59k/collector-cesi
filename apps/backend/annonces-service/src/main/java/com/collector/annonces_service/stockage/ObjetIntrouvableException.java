package com.collector.annonces_service.stockage;

/** L'objet demande n'existe pas dans le bucket. */
public class ObjetIntrouvableException extends RuntimeException {

    public ObjetIntrouvableException(String cle) {
        super("Objet introuvable dans le stockage : " + cle);
    }
}
