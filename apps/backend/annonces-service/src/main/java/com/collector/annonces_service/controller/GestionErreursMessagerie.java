package com.collector.annonces_service.controller;

import com.collector.annonces_service.service.ContactInterditException;
import com.collector.annonces_service.service.ConversationFermeeException;
import com.collector.annonces_service.service.ConversationImpossibleException;
import com.collector.annonces_service.service.ConversationIntrouvableException;
import com.collector.annonces_service.service.MessageInvalideException;
import com.collector.annonces_service.service.PaginationInvalideException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Erreurs de la messagerie (format RFC 9457), limitees a {@link ConversationController} et
 * prioritaires sur {@link GestionErreursApi}, dont les libelles parlent d'annonce. Les erreurs
 * communes (annonce introuvable, par exemple) restent traitees par GestionErreursApi.
 *
 * <p>Messages fixes ou destines a l'utilisateur : aucun detail interne n'est renvoye.
 */
@RestControllerAdvice(assignableTypes = ConversationController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GestionErreursMessagerie {

    /** Conversation inexistante ou d'autrui : meme reponse, l'existence n'est pas revelee. */
    @ExceptionHandler(ConversationIntrouvableException.class)
    ProblemDetail conversationIntrouvable() {
        return probleme(HttpStatus.NOT_FOUND, "Conversation introuvable", "Aucune conversation ne correspond a cet identifiant.");
    }

    @ExceptionHandler(ContactInterditException.class)
    ProblemDetail contactInterdit() {
        return probleme(HttpStatus.FORBIDDEN, "Contact interdit",
                "Tu ne peux pas ouvrir de conversation sur ta propre annonce.");
    }

    @ExceptionHandler(ConversationImpossibleException.class)
    ProblemDetail conversationImpossible() {
        return probleme(HttpStatus.CONFLICT, "Conversation impossible",
                "Le vendeur de cette annonce n'est pas identifie : elle ne peut pas recevoir de message.");
    }

    @ExceptionHandler(ConversationFermeeException.class)
    ProblemDetail conversationFermee() {
        return probleme(HttpStatus.CONFLICT, "Conversation fermee",
                "L'annonce a ete refusee par la moderation : la conversation reste lisible mais n'accepte plus de message.");
    }

    @ExceptionHandler(MessageInvalideException.class)
    ProblemDetail messageInvalide(MessageInvalideException exception) {
        return probleme(HttpStatus.BAD_REQUEST, "Message invalide", exception.getMessage());
    }

    @ExceptionHandler(PaginationInvalideException.class)
    ProblemDetail paginationInvalide(PaginationInvalideException exception) {
        return probleme(HttpStatus.BAD_REQUEST, "Pagination invalide", exception.getMessage());
    }

    /** Parametre de requete non numerique (page=abc) : la valeur rejetee n'est pas renvoyee. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail parametreInvalide() {
        return probleme(HttpStatus.BAD_REQUEST, "Requete invalide", "Un parametre de la requete n'a pas le bon format.");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail requeteInvalide(MethodArgumentNotValidException exception) {
        List<Map<String, String>> erreurs = exception.getBindingResult().getFieldErrors().stream()
                .map(erreur -> Map.of(
                        "champ", erreur.getField(),
                        "message", String.valueOf(erreur.getDefaultMessage())))
                .sorted(Comparator.comparing((Map<String, String> erreur) -> erreur.get("champ"))
                        .thenComparing(erreur -> erreur.get("message")))
                .toList();
        ProblemDetail probleme = probleme(HttpStatus.BAD_REQUEST, "Requete invalide",
                "Certains champs de la requete sont invalides.");
        probleme.setProperty("erreurs", erreurs);
        return probleme;
    }

    /** JSON illisible ou type incorrect : le message du parseur n'est jamais renvoye. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail corpsIllisible() {
        return probleme(HttpStatus.BAD_REQUEST, "Requete invalide", "Le corps de la requete n'est pas un JSON valide.");
    }

    private static ProblemDetail probleme(HttpStatus statut, String titre, String detail) {
        ProblemDetail probleme = ProblemDetail.forStatusAndDetail(statut, detail);
        probleme.setTitle(titre);
        return probleme;
    }
}
