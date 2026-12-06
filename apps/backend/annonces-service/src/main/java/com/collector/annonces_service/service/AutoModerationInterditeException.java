package com.collector.annonces_service.service;

/** Le moderateur est le vendeur de l'annonce : il ne peut pas decider de sa publication. */
public class AutoModerationInterditeException extends RuntimeException {

    public AutoModerationInterditeException(long id) {
        super("Auto-moderation interdite pour l'annonce " + id);
    }
}
