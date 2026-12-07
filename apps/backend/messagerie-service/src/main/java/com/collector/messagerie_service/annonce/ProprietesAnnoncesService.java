package com.collector.messagerie_service.annonce;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.time.Duration;

/**
 * Acces machine a machine a annonces-service (prefixe collector.annonces-service).
 *
 * @param url            adresse de base d'annonces-service, joignable depuis le service
 * @param tokenUri       point d'obtention de jeton de Keycloak
 * @param clientId       client Keycloak confidentiel dedie a la messagerie
 * @param clientSecret   secret de ce client (Secret Kubernetes, jamais dans Git)
 * @param scope          scope a demander a Keycloak ; facultatif (la permission est un role client)
 * @param delaiConnexion delai maximal d'etablissement d'une connexion
 * @param delaiReponse   delai maximal d'attente d'une reponse
 */
@ConfigurationProperties(prefix = "collector.annonces-service")
public record ProprietesAnnoncesService(String url, String tokenUri, String clientId, String clientSecret,
                                        String scope, Duration delaiConnexion, Duration delaiReponse) {

    public ProprietesAnnoncesService {
        delaiConnexion = delaiConnexion == null ? Duration.ofSeconds(2) : delaiConnexion;
        delaiReponse = delaiReponse == null ? Duration.ofSeconds(3) : delaiReponse;
    }

    /** Vrai si toutes les valeurs necessaires a un appel authentifie sont presentes (le scope est facultatif). */
    public boolean complete() {
        return StringUtils.hasText(url) && StringUtils.hasText(tokenUri) && StringUtils.hasText(clientId)
                && StringUtils.hasText(clientSecret);
    }

    /** Le secret n'apparait jamais dans les journaux. */
    @Override
    public String toString() {
        return "ProprietesAnnoncesService[url=" + url + ", tokenUri=" + tokenUri + ", clientId=" + clientId
                + ", scope=" + scope + ", clientSecret=" + (StringUtils.hasText(clientSecret) ? "****" : "absent") + "]";
    }
}
