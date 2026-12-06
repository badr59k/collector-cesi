package com.collector.annonces_service.controller;

import com.collector.annonces_service.service.AnnonceIntrouvableException;
import com.collector.annonces_service.service.AutoModerationInterditeException;
import com.collector.annonces_service.service.TransitionStatutInterditeException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Traduction centralisee des erreurs en reponses HTTP (format RFC 9457).
 *
 * <p>Les messages sont fixes ou issus des contraintes de validation : aucune information
 * interne (requete SQL, classe, pile, valeur rejetee) n'est renvoyee au client.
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

    /** Decision de moderation sur une annonce qui n'est plus (ou pas) en attente. */
    @ExceptionHandler(TransitionStatutInterditeException.class)
    ProblemDetail transitionInterdite() {
        ProblemDetail probleme = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT, "Seule une annonce en attente de moderation peut etre approuvee ou refusee.");
        probleme.setTitle("Transition de statut interdite");
        return probleme;
    }

    /** Un administrateur qui est aussi le vendeur de l'annonce ne peut pas la moderer. */
    @ExceptionHandler(AutoModerationInterditeException.class)
    ProblemDetail autoModerationInterdite() {
        ProblemDetail probleme = ProblemDetail.forStatusAndDetail(
                HttpStatus.FORBIDDEN, "Une annonce ne peut pas etre moderee par son propre vendeur.");
        probleme.setTitle("Moderation interdite");
        return probleme;
    }

    /** Champs invalides : la liste indique chaque champ et la regle non respectee. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail requeteInvalide(MethodArgumentNotValidException exception) {
        List<Map<String, String>> erreurs = exception.getBindingResult().getFieldErrors().stream()
                .map(erreur -> Map.of(
                        "champ", erreur.getField(),
                        "message", String.valueOf(erreur.getDefaultMessage())))
                .sorted(Comparator.comparing((Map<String, String> erreur) -> erreur.get("champ"))
                        .thenComparing(erreur -> erreur.get("message")))
                .toList();
        ProblemDetail probleme = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Certains champs de l'annonce sont invalides.");
        probleme.setTitle("Requete invalide");
        probleme.setProperty("erreurs", erreurs);
        return probleme;
    }

    /** JSON illisible ou type incorrect : le message du parseur n'est jamais renvoye. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail corpsIllisible() {
        ProblemDetail probleme = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Le corps de la requete n'est pas un JSON d'annonce valide.");
        probleme.setTitle("Requete invalide");
        return probleme;
    }
}
