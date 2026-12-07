package com.collector.messagerie_service.dto;

import com.collector.messagerie_service.model.Conversation;
import com.collector.messagerie_service.model.Message;

import java.time.Instant;

/**
 * Message tel que vu par un participant. Le contenu est du texte brut, a afficher comme tel
 * (jamais comme du HTML). L'auteur est designe par son role, sans identifiant Keycloak.
 */
public record MessageResponse(Long id, String auteur, boolean deMoi, String contenu, Instant envoyeLe) {

    public static MessageResponse depuis(Message message, Conversation conversation, String lecteurId) {
        String auteur = message.getExpediteurId().equals(conversation.getVendeurId())
                ? ConversationResponse.VENDEUR
                : ConversationResponse.ACHETEUR;
        return new MessageResponse(message.getId(), auteur, message.getExpediteurId().equals(lecteurId),
                message.getContenu(), message.getCreeLe());
    }
}
