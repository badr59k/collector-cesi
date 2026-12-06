package com.collector.annonces_service.controller;

import com.collector.annonces_service.dto.AnnonceResponse;
import com.collector.annonces_service.service.ModerationAnnonceService;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Moderation des annonces, reservee au role ADMIN (SecurityConfig). Les decisions ne lisent
 * aucun corps de requete : le statut cible est impose par l'URL appelee, jamais par le client.
 */
@RestController
@RequestMapping("/api/admin/annonces")
public class AdminAnnonceController {

    private final ModerationAnnonceService moderationAnnonceService;

    public AdminAnnonceController(ModerationAnnonceService moderationAnnonceService) {
        this.moderationAnnonceService = moderationAnnonceService;
    }

    /** Annonces en attente de moderation, triees par identifiant ; [] si aucune. */
    @GetMapping(path = "/en-attente", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<AnnonceResponse> listerEnAttente() {
        return moderationAnnonceService.listerEnAttente();
    }

    /** EN_ATTENTE -> PUBLIEE. 404 si absente, 409 si deja moderee, 403 si c'est sa propre annonce. */
    @PostMapping(path = "/{id:[0-9]{1,18}}/approuver", produces = MediaType.APPLICATION_JSON_VALUE)
    public AnnonceResponse approuver(@PathVariable long id, JwtAuthenticationToken authentification) {
        return moderationAnnonceService.approuver(id, moderateur(authentification));
    }

    /** EN_ATTENTE -> REFUSEE. Memes erreurs que l'approbation. */
    @PostMapping(path = "/{id:[0-9]{1,18}}/refuser", produces = MediaType.APPLICATION_JSON_VALUE)
    public AnnonceResponse refuser(@PathVariable long id, JwtAuthenticationToken authentification) {
        return moderationAnnonceService.refuser(id, moderateur(authentification));
    }

    /** Identifiant Keycloak immuable (claim "sub") du JWT valide. */
    private static String moderateur(JwtAuthenticationToken authentification) {
        return authentification.getToken().getSubject();
    }
}
