package com.collector.annonces_service.dto;

import com.collector.annonces_service.model.Annonce;

import java.math.BigDecimal;

/**
 * Annonce telle qu'exposee par l'API : l'entite JPA n'est jamais serialisee directement,
 * pour que son evolution (colonnes internes, relations) ne change pas le contrat HTTP.
 */
public record AnnonceResponse(Long id, String titre, String description, BigDecimal prix, String statut) {

    public static AnnonceResponse depuis(Annonce annonce) {
        return new AnnonceResponse(
                annonce.getId(),
                annonce.getTitre(),
                annonce.getDescription(),
                annonce.getPrix(),
                annonce.getStatut());
    }
}
