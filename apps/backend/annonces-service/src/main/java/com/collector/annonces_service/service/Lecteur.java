package com.collector.annonces_service.service;

import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.security.RoleCollector;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * Personne qui consulte des photos : anonyme, ou utilisateur authentifie par un JWT valide.
 *
 * @param sub            claim "sub" du JWT, null si anonyme
 * @param vendeur        role SELLER ou ADMIN (peut posseder des annonces)
 * @param administrateur role ADMIN (moderation)
 */
public record Lecteur(String sub, boolean vendeur, boolean administrateur) {

    public static Lecteur anonyme() {
        return new Lecteur(null, false, false);
    }

    /** Lecteur issu de l'authentification Spring Security ; anonyme sans JWT. */
    public static Lecteur depuis(Authentication authentification) {
        if (!(authentification instanceof JwtAuthenticationToken jwt) || !jwt.isAuthenticated()) {
            return anonyme();
        }
        Set<String> roles = jwt.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
        boolean administrateur = roles.contains(RoleCollector.ADMIN.autorite().getAuthority());
        boolean vendeur = administrateur || roles.contains(RoleCollector.SELLER.autorite().getAuthority());
        return new Lecteur(jwt.getToken().getSubject(), vendeur, administrateur);
    }

    /** Proprietaire de l'annonce (vendeur ou administrateur dont le "sub" correspond). */
    public boolean estProprietaire(Annonce annonce) {
        return vendeur && sub != null && sub.equals(annonce.getVendeurId());
    }

    /**
     * Regles de visibilite des photos :
     * <ul>
     *   <li>annonce PUBLIEE : tout le monde ;</li>
     *   <li>annonce non publiee : son proprietaire ;</li>
     *   <li>annonce EN_ATTENTE : aussi les administrateurs, pour la moderation. Une annonce
     *       REFUSEE d'un autre vendeur reste privee, meme pour un administrateur.</li>
     * </ul>
     */
    public boolean peutVoir(Annonce annonce) {
        return Annonce.STATUT_PUBLIEE.equals(annonce.getStatut())
                || estProprietaire(annonce)
                || (administrateur && Annonce.STATUT_EN_ATTENTE.equals(annonce.getStatut()));
    }
}
