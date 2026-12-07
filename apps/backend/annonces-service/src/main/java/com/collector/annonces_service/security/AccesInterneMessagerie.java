package com.collector.annonces_service.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import java.util.Collection;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Autorisation des routes internes reservees a messagerie-service.
 *
 * <p>Le jeton a deja ete valide par le serveur de ressources : signature (JWKS de Keycloak),
 * "iss", expiration, audience collector-api et "sub". Cette classe exige en plus, ensemble :
 * <ol>
 *   <li><b>l'identite du client technique</b> : "azp" ET "client_id" egaux au client configure.
 *       Keycloak n'ajoute "client_id" qu'aux jetons obtenus en client credentials (scope
 *       service_account), jamais aux jetons d'utilisateurs : un utilisateur, meme ADMIN, ou un
 *       utilisateur connecte via ce client, est refuse ;</li>
 *   <li><b>la permission dediee</b> : le role client configure, dans
 *       resource_access.&lt;client de ressource&gt;.roles. Les roles realm (BUYER, SELLER, ADMIN) et
 *       les scopes ne donnent jamais acces.</li>
 * </ol>
 * Configuration absente ou incomplete : tout est refuse (echec ferme). Aucune valeur du jeton
 * n'est journalisee.
 */
public class AccesInterneMessagerie implements AuthorizationManager<RequestAuthorizationContext> {

    /** Claim pose par le scope Keycloak service_account (client credentials uniquement). */
    static final String CLAIM_CLIENT_ID = "client_id";
    static final String CLAIM_AZP = "azp";
    static final String CLAIM_ACCES_RESSOURCES = "resource_access";

    private static final AuthorizationDecision REFUS = new AuthorizationDecision(false);
    private static final AuthorizationDecision ACCORD = new AuthorizationDecision(true);
    private static final Logger LOG = LoggerFactory.getLogger(AccesInterneMessagerie.class);

    private final ProprietesAccesInterne proprietes;

    public AccesInterneMessagerie(ProprietesAccesInterne proprietes) {
        this.proprietes = proprietes;
        if (!proprietes.complete()) {
            LOG.warn("Acces interne de messagerie-service non configure (collector.interne.messagerie.*) : "
                    + "toutes les requetes internes seront refusees");
        }
    }

    @Override
    public AuthorizationResult authorize(Supplier<? extends Authentication> authentification,
                                         RequestAuthorizationContext contexte) {
        if (!proprietes.complete()) {
            return REFUS;
        }
        Authentication courante = authentification.get();
        if (!(courante instanceof JwtAuthenticationToken jeton) || !jeton.isAuthenticated()) {
            return REFUS;
        }
        Jwt jwt = jeton.getToken();
        boolean clientTechnique = proprietes.clientId().equals(jwt.getClaimAsString(CLAIM_AZP))
                && proprietes.clientId().equals(jwt.getClaimAsString(CLAIM_CLIENT_ID));
        return clientTechnique && porteLeRole(jwt) ? ACCORD : REFUS;
    }

    /** Role client present dans resource_access.&lt;client de ressource&gt;.roles ; toute autre forme est refusee. */
    private boolean porteLeRole(Jwt jwt) {
        if (!(jwt.getClaims().get(CLAIM_ACCES_RESSOURCES) instanceof Map<?, ?> accesParClient)) {
            return false;
        }
        if (!(accesParClient.get(proprietes.clientRessource()) instanceof Map<?, ?> acces)) {
            return false;
        }
        return acces.get("roles") instanceof Collection<?> roles && roles.contains(proprietes.role());
    }
}
