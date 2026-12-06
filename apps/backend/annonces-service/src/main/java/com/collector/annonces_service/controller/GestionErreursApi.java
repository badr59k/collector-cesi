package com.collector.annonces_service.controller;

import com.collector.annonces_service.service.AnnonceIntrouvableException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Traduction centralisee des erreurs metier en reponses HTTP (format RFC 9457).
 *
 * <p>Les messages sont fixes : aucune information interne (requete SQL, classe, pile)
 * n'est renvoyee au client.
 */
@RestControllerAdvice
public class GestionErreursApi {

    @ExceptionHandler(AnnonceIntrouvableException.class)
    ProblemDetail annonceIntrouvable() {
        ProblemDetail probleme = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Aucune annonce ne correspond a cet identifiant.");
        probleme.setTitle("Annonce introuvable");
        return probleme;
    }
}
