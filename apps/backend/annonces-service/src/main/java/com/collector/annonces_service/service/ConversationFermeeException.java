package com.collector.annonces_service.service;

/** Annonce refusee par la moderation : la conversation reste lisible mais n'accepte plus de message. */
public class ConversationFermeeException extends RuntimeException {

    public ConversationFermeeException(long conversationId) {
        super("Conversation fermee : " + conversationId);
    }
}
