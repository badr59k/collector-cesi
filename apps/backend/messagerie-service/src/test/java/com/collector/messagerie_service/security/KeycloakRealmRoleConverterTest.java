package com.collector.messagerie_service.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class KeycloakRealmRoleConverterTest {

    private final KeycloakRealmRoleConverter convertisseur = new KeycloakRealmRoleConverter();

    @ParameterizedTest(name = "{0}")
    @MethodSource("rolesReconnus")
    void convertitLesRolesCollector(String cas, List<String> roles, Set<String> autoritesAttendues) {
        Jwt jwt = jwtAvec(Map.of("realm_access", Map.of("roles", roles)));

        assertThat(noms(convertisseur.convert(jwt))).containsExactlyInAnyOrderElementsOf(autoritesAttendues);
    }

    static Stream<Arguments> rolesReconnus() {
        return Stream.of(
                arguments("BUYER", List.of("BUYER"), Set.of("ROLE_BUYER")),
                arguments("SELLER", List.of("SELLER"), Set.of("ROLE_SELLER")),
                arguments("ADMIN", List.of("ADMIN"), Set.of("ROLE_ADMIN")),
                arguments("acheteur et vendeur", List.of("BUYER", "SELLER"), Set.of("ROLE_BUYER", "ROLE_SELLER")),
                arguments("doublon", List.of("ADMIN", "ADMIN"), Set.of("ROLE_ADMIN")),
                arguments("roles Keycloak par defaut ignores",
                        List.of("offline_access", "uma_authorization", "default-roles-collector", "BUYER"),
                        Set.of("ROLE_BUYER")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("claimsSansRoleExploitable")
    void aucuneAutoritePourUnClaimAbsentMalformeOuInattendu(String cas, Map<String, Object> claims) {
        assertThat(convertisseur.convert(jwtAvec(claims))).isEmpty();
    }

    static Stream<Arguments> claimsSansRoleExploitable() {
        return Stream.of(
                arguments("realm_access absent", Map.of()),
                arguments("realm_access texte", Map.of("realm_access", "ADMIN")),
                arguments("realm_access liste", Map.of("realm_access", List.of("ADMIN"))),
                arguments("roles absent", Map.of("realm_access", Map.of())),
                arguments("roles null", Map.of("realm_access", Collections.singletonMap("roles", null))),
                arguments("roles texte", Map.of("realm_access", Map.of("roles", "ADMIN"))),
                arguments("roles objet", Map.of("realm_access", Map.of("roles", Map.of("ADMIN", true)))),
                arguments("roles nombre", Map.of("realm_access", Map.of("roles", 1))),
                arguments("roles vide", Map.of("realm_access", Map.of("roles", List.of()))),
                arguments("casse differente", roles("admin", "Admin", "buyer")),
                arguments("prefixe ROLE_ deja present", roles("ROLE_ADMIN")),
                arguments("espaces", roles(" ADMIN", "ADMIN ", "")),
                arguments("role inconnu", roles("SUPERADMIN", "ROOT")),
                arguments("valeurs non textuelles",
                        Map.of("realm_access", Map.of("roles",
                                Arrays.asList(null, 42, true, Map.of("name", "ADMIN"), List.of("ADMIN"))))),
                arguments("role de client uniquement",
                        Map.of("resource_access",
                                Map.of("collector-frontend", Map.of("roles", List.of("ADMIN"))))),
                arguments("role dans le scope uniquement", Map.of("scope", "ADMIN")));
    }

    @Test
    void conserveLesRolesValidesParmiDesValeursInvalides() {
        Jwt jwt = jwtAvec(Map.of("realm_access", Map.of("roles", Arrays.asList("SELLER", null, 42, "admin"))));

        assertThat(noms(convertisseur.convert(jwt))).containsExactly("ROLE_SELLER");
    }

    private static Map<String, Object> roles(String... roles) {
        return Map.of("realm_access", Map.of("roles", List.of(roles)));
    }

    private static Jwt jwtAvec(Map<String, Object> claims) {
        return Jwt.withTokenValue("jeton")
                .header("alg", "RS256")
                .subject("utilisateur-test")
                .claims(c -> c.putAll(claims))
                .build();
    }

    private static List<String> noms(Collection<GrantedAuthority> autorites) {
        return autorites.stream().map(GrantedAuthority::getAuthority).toList();
    }
}
