package com.collector.messagerie_service.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Convertit les roles realm Keycloak ({@code realm_access.roles}) en autorites Spring Security.
 *
 * <p>Seuls les roles de {@link RoleCollector} sont retenus : BUYER, SELLER et ADMIN deviennent
 * ROLE_BUYER, ROLE_SELLER et ROLE_ADMIN. Tout le reste est ignore sans erreur, pour qu'un jeton
 * inattendu ne donne jamais plus de droits :
 * <ul>
 *   <li>claim absent, ou d'un autre type qu'un objet JSON ;</li>
 *   <li>{@code roles} absent, ou d'un autre type qu'une liste ;</li>
 *   <li>valeurs non textuelles, casse differente, prefixe {@code ROLE_} deja present,
 *       roles Keycloak par defaut ({@code offline_access}, {@code default-roles-...}).</li>
 * </ul>
 * Les roles de client ({@code resource_access}) ne sont pas lus.
 */
public final class KeycloakRealmRoleConverter implements Converter<Jwt, Collection<GrantedAuthority>> {

    static final String CLAIM_REALM_ACCESS = "realm_access";
    static final String CLE_ROLES = "roles";

    @Override
    public Collection<GrantedAuthority> convert(Jwt jwt) {
        if (!(jwt.getClaims().get(CLAIM_REALM_ACCESS) instanceof Map<?, ?> realmAccess)) {
            return Set.of();
        }
        if (!(realmAccess.get(CLE_ROLES) instanceof Collection<?> roles)) {
            return Set.of();
        }

        Set<GrantedAuthority> autorites = new LinkedHashSet<>();
        for (Object role : roles) {
            if (role instanceof String nom) {
                RoleCollector.depuisRoleKeycloak(nom)
                        .map(RoleCollector::autorite)
                        .ifPresent(autorites::add);
            }
        }
        return Collections.unmodifiableSet(autorites);
    }
}
