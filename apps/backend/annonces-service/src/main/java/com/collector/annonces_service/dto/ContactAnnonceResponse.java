package com.collector.annonces_service.dto;

import com.collector.annonces_service.model.Annonce;

/**
 * Contrat interne GET /api/interne/annonces/{id}/contact, reserve a messagerie-service.
 *
 * <p>Strictement les trois champs necessaires pour ouvrir une conversation ou y ecrire : jamais le
 * titre, la description, le prix ni les photos. Le format est fige par les exemples partages
 * apps/backend/contrats/annonces-contact/*.json, verifies des deux cotes.
 *
 * @param statut    EN_ATTENTE, PUBLIEE ou REFUSEE (statut reel, meme si l'annonce n'est pas publique)
 * @param vendeurId claim "sub" du proprietaire ; null pour une annonce historique sans proprietaire
 */
public record ContactAnnonceResponse(Long annonceId, String statut, String vendeurId) {

    public static ContactAnnonceResponse depuis(Annonce annonce) {
        return new ContactAnnonceResponse(annonce.getId(), annonce.getStatut(), annonce.getVendeurId());
    }
}
