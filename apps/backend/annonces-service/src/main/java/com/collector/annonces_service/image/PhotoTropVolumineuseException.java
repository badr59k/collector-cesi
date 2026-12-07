package com.collector.annonces_service.image;

/** Fichier de plus de 5 Mo (413). */
public class PhotoTropVolumineuseException extends RuntimeException {

    public PhotoTropVolumineuseException() {
        super("La photo depasse 5 Mo");
    }
}
