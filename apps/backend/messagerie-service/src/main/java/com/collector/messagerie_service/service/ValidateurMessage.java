package com.collector.messagerie_service.service;

import com.collector.messagerie_service.model.Message;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Validation serveur d'un message, independante du frontend (le controle du navigateur n'est
 * qu'une aide : il peut etre contourne).
 *
 * <ul>
 *   <li>texte brut : il est stocke et renvoye tel quel, jamais interprete comme du HTML ;</li>
 *   <li>fins de ligne normalisees, espaces de bordure retires, message non vide ;</li>
 *   <li>2000 caracteres au plus (points de code Unicode, comme PostgreSQL) ;</li>
 *   <li>caracteres de controle refuses, sauf saut de ligne et tabulation ;</li>
 *   <li>coordonnees refusees : adresse email, numero de telephone, paiement hors plateforme.
 *       Memes principes que detecterCoordonnees (frontend, src/lib/regles.ts), reecrits ici.</li>
 * </ul>
 */
@Component
public class ValidateurMessage {

    /**
     * Tolerance Unicode (espaces insecables, chiffres) : memes classes que les expressions JavaScript.
     * La premiere classe du motif email est possessive (++) : le caractere qui la suit (espace, @,
     * parenthese, crochet) n'en fait jamais partie ; resultat identique, sans retour arriere couteux.
     */
    private static final int OPTIONS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS;

    private record Coordonnee(String libelle, Pattern motif) {
    }

    private static final List<Coordonnee> COORDONNEES = List.of(
            new Coordonnee("une adresse email",
                    Pattern.compile("[a-z0-9._%+-]++\\s*(?:@|\\(at\\)|\\[at\\]|\\sat\\s)\\s*[a-z0-9.-]+\\.[a-z]{2,}", OPTIONS)),
            new Coordonnee("un numero de telephone",
                    Pattern.compile("(?:\\+33|0033|\\b0)\\s*[1-9](?:[\\s.-]*\\d{2}){4}", OPTIONS)),
            new Coordonnee("un moyen de paiement hors plateforme",
                    Pattern.compile("\\b(?:paypal|lydia|virement|iban|western\\s*union|wero)\\b", OPTIONS)));

    /**
     * @return le message a enregistrer (normalise)
     * @throws MessageInvalideException si le message est refuse
     */
    public String valider(String brut) {
        if (brut == null) {
            throw new MessageInvalideException("Le message est obligatoire.");
        }
        String texte = brut.replace("\r\n", "\n").replace('\r', '\n').strip();
        if (texte.isEmpty()) {
            throw new MessageInvalideException("Le message ne peut pas etre vide.");
        }
        // Longueur verifiee avant les expressions : leur cout reste borne.
        if (texte.codePointCount(0, texte.length()) > Message.LONGUEUR_MAX) {
            throw new MessageInvalideException(
                    "Le message ne doit pas depasser " + Message.LONGUEUR_MAX + " caracteres.");
        }
        if (texte.codePoints().anyMatch(ValidateurMessage::interdit)) {
            throw new MessageInvalideException("Le message contient des caracteres non autorises.");
        }
        for (Coordonnee coordonnee : COORDONNEES) {
            if (coordonnee.motif().matcher(texte).find()) {
                throw new MessageInvalideException("Pour ta securite, un message ne peut pas contenir "
                        + coordonnee.libelle() + ". Les echanges et paiements restent sur Collector.");
            }
        }
        return texte;
    }

    /** Caractere de controle (hors saut de ligne et tabulation) ou demi-paire de substitution isolee. */
    private static boolean interdit(int caractere) {
        int type = Character.getType(caractere);
        return (type == Character.CONTROL && caractere != '\n' && caractere != '\t') || type == Character.SURROGATE;
    }
}
