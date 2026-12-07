package com.collector.annonces_service.controller;

import com.collector.annonces_service.image.FormatPhotoNonAccepteException;
import com.collector.annonces_service.image.PhotoInvalideException;
import com.collector.annonces_service.image.PhotoTropVolumineuseException;
import com.collector.annonces_service.service.AnnonceIntrouvableException;
import com.collector.annonces_service.service.LimitePhotosAtteinteException;
import com.collector.annonces_service.service.PhotoIntrouvableException;
import com.collector.annonces_service.stockage.StockageIndisponibleException;
import com.collector.annonces_service.service.AutoModerationInterditeException;
import com.collector.annonces_service.service.TransitionStatutInterditeException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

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

    @ExceptionHandler(PhotoIntrouvableException.class)
    ProblemDetail photoIntrouvable() {
        return probleme(HttpStatus.NOT_FOUND, "Photo introuvable", "Aucune photo ne correspond a cet identifiant.");
    }

    @ExceptionHandler(LimitePhotosAtteinteException.class)
    ProblemDetail limitePhotosAtteinte() {
        return probleme(HttpStatus.CONFLICT, "Limite de photos atteinte", "Une annonce peut avoir au plus 5 photos.");
    }

    @ExceptionHandler(FormatPhotoNonAccepteException.class)
    ProblemDetail formatPhotoNonAccepte(FormatPhotoNonAccepteException exception) {
        return probleme(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Format de photo non accepte", exception.getMessage());
    }

    @ExceptionHandler(PhotoInvalideException.class)
    ProblemDetail photoInvalide(PhotoInvalideException exception) {
        return probleme(HttpStatus.UNPROCESSABLE_CONTENT, "Photo invalide", exception.getMessage());
    }

    /** Fichier de plus de 5 Mo, detecte par le controleur ou des la lecture multipart. */
    @ExceptionHandler({PhotoTropVolumineuseException.class, MaxUploadSizeExceededException.class})
    ProblemDetail photoTropVolumineuse() {
        return probleme(HttpStatus.CONTENT_TOO_LARGE, "Photo trop volumineuse", "Une photo ne doit pas depasser 5 Mo.");
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    ProblemDetail fichierManquant() {
        return probleme(HttpStatus.BAD_REQUEST, "Requete invalide", "La partie multipart \"fichier\" est obligatoire.");
    }

    /** Stockage non configure ou injoignable : aucun detail technique (adresse, bucket) renvoye. */
    @ExceptionHandler(StockageIndisponibleException.class)
    ProblemDetail stockageIndisponible() {
        return probleme(HttpStatus.SERVICE_UNAVAILABLE, "Stockage des photos indisponible",
                "Les photos ne peuvent pas etre traitees pour le moment. Reessayez plus tard.");
    }

    private static ProblemDetail probleme(HttpStatus statut, String titre, String detail) {
        ProblemDetail probleme = ProblemDetail.forStatusAndDetail(statut, detail);
        probleme.setTitle(titre);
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
