package com.collector.messagerie_service.service;

/** Parametres de pagination hors bornes ; le message est destine a l'utilisateur. */
public class PaginationInvalideException extends RuntimeException {

    public PaginationInvalideException(String message) {
        super(message);
    }
}
