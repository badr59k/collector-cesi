package com.collector.annonces_service.image;

/** Fichier illisible, corrompu ou aux dimensions excessives (422). */
public class PhotoInvalideException extends RuntimeException {

    public PhotoInvalideException(String message) {
        super(message);
    }
}
