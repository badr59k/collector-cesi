package com.collector.messagerie_service.security;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Arrays;
import java.util.Optional;

/**
 * Roles metier de Collector, declares comme roles realm dans Keycloak.
 *
 * <p>Liste blanche : seul un role figurant ici devient une autorite Spring Security.
 * Les noms sont compares a l'identique (casse comprise), comme dans Keycloak.
 */
public enum RoleCollector {
    BUYER,
    SELLER,
    ADMIN;

    private static final String PREFIXE_ROLE = "ROLE_";

    /** Autorite Spring Security correspondante, par exemple {@code ROLE_SELLER}. */
    public GrantedAuthority autorite() {
        return new SimpleGrantedAuthority(PREFIXE_ROLE + name());
    }

    /** Retrouve le role Collector correspondant exactement a un nom de role Keycloak. */
    static Optional<RoleCollector> depuisRoleKeycloak(String nom) {
        return Arrays.stream(values())
                .filter(role -> role.name().equals(nom))
                .findFirst();
    }
}
