package com.collector.messagerie_service.annonce;

import java.util.Optional;

/**
 * Resolveur utilise quand l'acces a annonces-service n'est pas configure : toute resolution
 * echoue (echec ferme). Aucune annonce n'est jamais supposee publiee ni aucun vendeur invente.
 */
public class ResolveurAnnonceIndisponible implements ResolveurAnnonce {

    @Override
    public Optional<AnnonceContact> resoudre(long annonceId) {
        throw new AnnoncesIndisponiblesException("Acces a annonces-service non configure");
    }
}
