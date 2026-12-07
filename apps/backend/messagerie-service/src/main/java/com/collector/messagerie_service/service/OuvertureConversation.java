package com.collector.messagerie_service.service;

import com.collector.messagerie_service.dto.ConversationResponse;

/**
 * Resultat d'une ouverture de conversation.
 *
 * @param creee vrai si la conversation vient d'etre creee, faux si elle existait deja
 */
public record OuvertureConversation(ConversationResponse conversation, boolean creee) {
}
