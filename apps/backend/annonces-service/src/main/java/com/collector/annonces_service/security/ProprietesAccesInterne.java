package com.collector.annonces_service.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/**
 * Acces machine a machine de messagerie-service aux routes internes
 * (prefixe collector.interne.messagerie).
 *
 * @param clientId        client Keycloak de la messagerie (claims "azp" et "client_id" du jeton)
 * @param clientRessource client Keycloak qui porte le role, et dont le nom est l'audience de l'API
 * @param role            role client dedie a la resolution des annonces
 */
@ConfigurationProperties(prefix = "collector.interne.messagerie")
public record ProprietesAccesInterne(String clientId, String clientRessource, String role) {

    /** Vrai si les trois valeurs sont presentes ; sinon, toute requete interne est refusee. */
    public boolean complete() {
        return StringUtils.hasText(clientId) && StringUtils.hasText(clientRessource) && StringUtils.hasText(role);
    }
}
