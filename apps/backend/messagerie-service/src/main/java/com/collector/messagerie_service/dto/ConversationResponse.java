package com.collector.messagerie_service.dto;

import com.collector.messagerie_service.model.Conversation;

import java.time.Instant;

/**
 * Conversation telle que vue par l'un de ses participants. Aucun identifiant Keycloak n'est
 * expose : seul le role du lecteur (ACHETEUR ou VENDEUR) est indique.
 *
 * <p>Seul l'identifiant de l'annonce est donne : titre, prix et photos se lisent sur l'API publique
 * d'annonces-service, qui ne montre qu'une annonce publiee. La messagerie ne divulgue donc jamais
 * le contenu d'une annonce en attente ou refusee.
 *
 * @param monRole role du lecteur dans la conversation
 */
public record ConversationResponse(Long id, Long annonceId, String monRole, Instant creeeLe, Instant misAJourLe) {

    public static final String ACHETEUR = "ACHETEUR";
    public static final String VENDEUR = "VENDEUR";

    /** @param lecteurId claim "sub" du lecteur, participant de la conversation */
    public static ConversationResponse depuis(Conversation conversation, String lecteurId) {
        String role = lecteurId.equals(conversation.getVendeurId()) ? VENDEUR : ACHETEUR;
        return new ConversationResponse(conversation.getId(), conversation.getAnnonceId(), role,
                conversation.getCreeeLe(), conversation.getMisAJourLe());
    }
}
