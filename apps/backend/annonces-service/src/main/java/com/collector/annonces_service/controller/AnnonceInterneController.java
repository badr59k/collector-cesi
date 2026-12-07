package com.collector.annonces_service.controller;

import com.collector.annonces_service.dto.ContactAnnonceResponse;
import com.collector.annonces_service.service.AnnonceService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Routes internes, appelees par les autres services de Collector et jamais par un navigateur.
 *
 * <p>L'acces est controle dans SecurityConfig par {@code AccesInterneMessagerie} : seul un jeton
 * machine a machine du client Keycloak de la messagerie, porteur du role client dedie, est accepte.
 * Les routes internes n'ont aucune configuration CORS : un navigateur ne peut pas les appeler.
 */
@RestController
@RequestMapping("/api/interne/annonces")
public class AnnonceInterneController {

    private final AnnonceService annonceService;

    public AnnonceInterneController(AnnonceService annonceService) {
        this.annonceService = annonceService;
    }

    /** Existence, statut reel et vendeur d'une annonce ; 404 si elle n'existe pas. */
    @GetMapping(path = "/{id:[0-9]{1,18}}/contact", produces = MediaType.APPLICATION_JSON_VALUE)
    public ContactAnnonceResponse lireContact(@PathVariable long id) {
        return annonceService.lireContactInterne(id);
    }
}
