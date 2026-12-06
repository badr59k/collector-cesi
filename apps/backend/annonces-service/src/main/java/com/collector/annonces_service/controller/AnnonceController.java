package com.collector.annonces_service.controller;

import com.collector.annonces_service.dto.AnnonceResponse;
import com.collector.annonces_service.service.AnnonceService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Consultation publique du catalogue des annonces. */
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

    /** Conserve provisoirement pour les usages existants ; a retirer avec le front. */
    @GetMapping("/bonjour")
    public String getAnnoncesBonjour() {
        return "Bienvenue sur Collector, la marketplace des passionnés !!";
    }
}
