package com.collector.messagerie_service.service;

/** Conversation inexistante, ou dont l'utilisateur n'est pas participant : meme reponse (404),
 * pour ne jamais reveler l'existence d'une conversation d'autrui. */
public class ConversationIntrouvableException extends RuntimeException {

    public ConversationIntrouvableException(long id) {
        super("Conversation introuvable : " + id);
    }
}
