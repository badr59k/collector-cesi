package com.collector.messagerie_service.service;

/**
 * L'annonce de la conversation a ete refusee par la moderation ou supprimee (selon
 * annonces-service) : la conversation reste lisible mais n'accepte plus de message.
 */
public class ConversationFermeeException extends RuntimeException {

    public ConversationFermeeException(long conversationId) {
        super("Conversation fermee : " + conversationId);
    }
}
