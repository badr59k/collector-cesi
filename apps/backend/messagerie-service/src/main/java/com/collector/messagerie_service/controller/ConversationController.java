package com.collector.messagerie_service.controller;

import com.collector.messagerie_service.dto.ConversationRequest;
import com.collector.messagerie_service.dto.ConversationResponse;
import com.collector.messagerie_service.dto.MessageRequest;
import com.collector.messagerie_service.dto.MessageResponse;
import com.collector.messagerie_service.dto.PageReponse;
import com.collector.messagerie_service.service.MessagerieService;
import com.collector.messagerie_service.service.OuvertureConversation;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * Messagerie REST entre un acheteur et le vendeur d'une annonce (sans WebSocket en V1).
 *
 * <p>Toutes les routes exigent un JWT (roles verifies dans SecurityConfig). L'utilisateur est
 * toujours le claim "sub" du jeton valide ; l'appartenance a la conversation est verifiee par
 * {@link MessagerieService} a chaque acces.
 */
@RestController
@RequestMapping("/api/conversations")
public class ConversationController {

    private final MessagerieService messagerieService;

    public ConversationController(MessagerieService messagerieService) {
        this.messagerieService = messagerieService;
    }

    /**
     * Ouvre (201) ou retrouve (200) la conversation de l'acheteur sur une annonce. Dans les deux
     * cas, l'en-tete Location donne l'adresse de la conversation.
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ConversationResponse> ouvrirConversation(@Valid @RequestBody ConversationRequest requete,
            JwtAuthenticationToken authentification) {
        OuvertureConversation ouverture =
                messagerieService.ouvrirConversation(requete.annonceId(), utilisateur(authentification));
        URI adresse = URI.create("/api/conversations/" + ouverture.conversation().id());
        ResponseEntity.BodyBuilder reponse = ouverture.creee()
                ? ResponseEntity.created(adresse)
                : ResponseEntity.ok().location(adresse);
        return reponse.body(ouverture.conversation());
    }

    /** Mes conversations, acheteur ou vendeur ; pagination bornee (taille 1 a 50). */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public PageReponse<ConversationResponse> listerConversations(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int taille,
            JwtAuthenticationToken authentification) {
        return messagerieService.listerConversations(utilisateur(authentification), page, taille);
    }

    @GetMapping(path = "/{id:[0-9]{1,18}}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ConversationResponse consulterConversation(@PathVariable long id, JwtAuthenticationToken authentification) {
        return messagerieService.consulterConversation(id, utilisateur(authentification));
    }

    /** Historique chronologique ; pagination bornee (taille 1 a 50). */
    @GetMapping(path = "/{id:[0-9]{1,18}}/messages", produces = MediaType.APPLICATION_JSON_VALUE)
    public PageReponse<MessageResponse> listerMessages(@PathVariable long id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int taille,
            JwtAuthenticationToken authentification) {
        return messagerieService.listerMessages(id, utilisateur(authentification), page, taille);
    }

    @PostMapping(path = "/{id:[0-9]{1,18}}/messages",
            consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public MessageResponse envoyerMessage(@PathVariable long id, @Valid @RequestBody MessageRequest requete,
            JwtAuthenticationToken authentification) {
        return messagerieService.envoyerMessage(id, utilisateur(authentification), requete.contenu());
    }

    /** Identifiant Keycloak immuable (claim "sub") du JWT valide, jamais une valeur du client. */
    private static String utilisateur(JwtAuthenticationToken authentification) {
        return authentification.getToken().getSubject();
    }
}
