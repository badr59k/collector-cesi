package com.collector.annonces_service.service;

/** L'annonce n'est pas dans le statut requis par la decision demandee (par exemple deja moderee). */
public class TransitionStatutInterditeException extends RuntimeException {

    public TransitionStatutInterditeException(long id) {
        super("Transition de statut interdite pour l'annonce " + id);
    }
}
