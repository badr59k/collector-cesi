package com.collector.messagerie_service.service;

/** Message refuse par la validation serveur ; le message est destine a l'utilisateur. */
public class MessageInvalideException extends RuntimeException {

    public MessageInvalideException(String message) {
        super(message);
    }
}
