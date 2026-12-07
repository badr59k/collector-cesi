package com.collector.messagerie_service.annonce;

/**
 * Etat d'une annonce tel que donne par annonces-service, pour la messagerie uniquement.
 *
 * @param annonceId identifiant de l'annonce
 * @param statut    EN_ATTENTE, PUBLIEE ou REFUSEE
 * @param vendeurId claim "sub" du vendeur ; null pour une annonce historique sans vendeur connu
 */
public record AnnonceContact(long annonceId, String statut, String vendeurId) {

    public static final String PUBLIEE = "PUBLIEE";
    public static final String EN_ATTENTE = "EN_ATTENTE";
    public static final String REFUSEE = "REFUSEE";

    /** Une conversation ne peut etre ouverte que sur une annonce publiee. */
    public boolean publiee() {
        return PUBLIEE.equals(statut);
    }

    public boolean vendeurConnu() {
        return vendeurId != null && !vendeurId.isBlank();
    }

    /**
     * Ecriture dans une conversation existante : autorisee tant que l'annonce n'est pas refusee
     * (une annonce repassee EN_ATTENTE apres modification reste joignable).
     */
    public boolean ecritureOuverte() {
        return !REFUSEE.equals(statut);
    }
}
