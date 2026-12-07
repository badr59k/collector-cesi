package com.collector.annonces_service.image;

/** Format absent de la liste JPEG, PNG, WebP, ou type declare different du contenu reel (415). */
public class FormatPhotoNonAccepteException extends RuntimeException {

    public FormatPhotoNonAccepteException(String message) {
        super(message);
    }
}
