package com.collector.messagerie_service.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotNull;

/**
 * Message a envoyer. L'expediteur est le claim "sub" du JWT ; la conversation vient de l'URL.
 * Le contenu est valide par le serveur (ValidateurMessage) : vide, trop long, caracteres de
 * controle et coordonnees refuses.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record MessageRequest(
        @NotNull(message = "Le contenu du message est obligatoire.")
        String contenu) {
}
