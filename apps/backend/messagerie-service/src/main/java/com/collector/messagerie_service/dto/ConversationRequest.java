package com.collector.messagerie_service.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Demande d'ouverture d'une conversation : seule l'annonce est fournie.
 *
 * <p>Ni l'acheteur ni le vendeur ne font partie du contrat : l'acheteur est le claim "sub" du
 * JWT, le vendeur est lu sur l'annonce en base. Un champ en trop dans le JSON (par exemple
 * "vendeurId" ou "acheteurId") est ignore et ne peut rien changer.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ConversationRequest(
        @NotNull(message = "L'identifiant de l'annonce est obligatoire.")
        @Positive(message = "L'identifiant de l'annonce doit etre positif.")
        Long annonceId) {
}
