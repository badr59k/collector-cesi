package com.collector.annonces_service.controller;

import com.collector.annonces_service.dto.AnnonceCreationRequest;
import com.collector.annonces_service.dto.AnnonceResponse;
import com.collector.annonces_service.service.AnnonceService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** API des annonces : consultation publique du catalogue et creation par un vendeur. */
@RestController
@RequestMapping("/api/annonces")
public class AnnonceController {

    private final AnnonceService annonceService;

    public AnnonceController(AnnonceService annonceService) {
        this.annonceService = annonceService;
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public List<AnnonceResponse> listerAnnonces() {
        return annonceService.listerAnnonces();
    }

    /**
     * Identifiant numerique uniquement (au plus 18 chiffres, donc toujours un long valide) :
     * "/bonjour" ou toute autre route textuelle n'est jamais interpretee comme un identifiant.
     * Le meme motif est autorise dans SecurityConfig.
     */
    @GetMapping(path = "/{id:[0-9]{1,18}}", produces = MediaType.APPLICATION_JSON_VALUE)
    public AnnonceResponse trouverAnnonce(@PathVariable long id) {
        return annonceService.trouverAnnonce(id);
    }

    /**
     * Creation d'une annonce par un vendeur (role SELLER ou ADMIN, verifie dans SecurityConfig).
     *
     * <p>Le vendeur est l'identifiant immuable du JWT valide (claim "sub"), jamais une valeur
     * du corps JSON. L'annonce est creee EN_ATTENTE : pas d'en-tete Location, car son URL publique
     * repondrait 404 tant qu'elle n'est pas publiee.
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AnnonceResponse creerAnnonce(@Valid @RequestBody AnnonceCreationRequest requete,
            JwtAuthenticationToken authentification) {
        return annonceService.creerAnnonce(requete, authentification.getToken().getSubject());
    }

    /** Conserve provisoirement pour les usages existants ; a retirer avec le front. */
    @GetMapping("/bonjour")
    public String getAnnoncesBonjour() {
        return "Bienvenue sur Collector, la marketplace des passionnés !!";
    }
}
