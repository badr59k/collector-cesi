package com.collector.annonces_service.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Decision d'acces a la route interne, a partir des claims reels d'un jeton Keycloak 26 obtenu en
 * client credentials (azp, client_id, resource_access) : identite du client technique ET role dedie.
 */
class AccesInterneMessagerieTest {

    private static final String CLIENT = "collector-messagerie";
    private static final ProprietesAccesInterne CONFIGURATION =
            new ProprietesAccesInterne(CLIENT, "collector-api", "contact-annonces");

    /** Claims d'un jeton technique valide de la messagerie ; {@code ajustement} les modifie. */
    static Jwt jeton(Consumer<Map<String, Object>> ajustement) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("sub", "5d0c3c87-service-account");
        claims.put("azp", CLIENT);
        claims.put("client_id", CLIENT);
        claims.put("preferred_username", "service-account-" + CLIENT);
        claims.put("resource_access", Map.of("collector-api", Map.of("roles", List.of("contact-annonces"))));
        ajustement.accept(claims);
        return Jwt.withTokenValue("jeton").header("alg", "RS256").claims(c -> c.putAll(claims)).build();
    }

    private static boolean autorise(ProprietesAccesInterne proprietes, Authentication authentification) {
        return new AccesInterneMessagerie(proprietes).authorize(() -> authentification, null).isGranted();
    }

    /** Comme le convertisseur du serveur de ressources : jeton valide, donc authentifie. */
    private static Authentication authentifie(Jwt jwt) {
        return new JwtAuthenticationToken(jwt, AuthorityUtils.NO_AUTHORITIES);
    }

    private static boolean autorise(Jwt jwt) {
        return autorise(CONFIGURATION, authentifie(jwt));
    }

    @Test
    void jetonTechniqueDeLaMessagerieAvecLeRoleDedieAccepte() {
        assertThat(autorise(jeton(claims -> { }))).isTrue();
    }

    static Stream<Arguments> jetonsRefuses() {
        return Stream.of(
                arguments("utilisateur ADMIN de l'application web", (Consumer<Map<String, Object>>) claims -> {
                    claims.put("azp", "collector-frontend");
                    claims.remove("client_id");
                    claims.remove("resource_access");
                    claims.put("realm_access", Map.of("roles", List.of("ADMIN", "BUYER", "SELLER")));
                }),
                arguments("utilisateur connecte via le client de la messagerie (pas de client_id)",
                        (Consumer<Map<String, Object>>) claims -> claims.remove("client_id")),
                arguments("jeton technique sans le role dedie",
                        (Consumer<Map<String, Object>>) claims -> claims.put("resource_access",
                                Map.of("collector-api", Map.of("roles", List.of("autre-role"))))),
                arguments("role dedie porte par un autre client de ressource",
                        (Consumer<Map<String, Object>>) claims -> claims.put("resource_access",
                                Map.of("autre-api", Map.of("roles", List.of("contact-annonces"))))),
                arguments("role dedie en role realm seulement", (Consumer<Map<String, Object>>) claims -> {
                    claims.remove("resource_access");
                    claims.put("realm_access", Map.of("roles", List.of("contact-annonces", "ADMIN")));
                }),
                arguments("role dedie mais autre client technique", (Consumer<Map<String, Object>>) claims -> {
                    claims.put("azp", "collector-paiement");
                    claims.put("client_id", "collector-paiement");
                }),
                arguments("azp et client_id incoherents",
                        (Consumer<Map<String, Object>>) claims -> claims.put("client_id", "collector-paiement")),
                arguments("scope au nom de la permission, sans role",
                        (Consumer<Map<String, Object>>) claims -> {
                            claims.remove("resource_access");
                            claims.put("scope", "contact-annonces annonces:contact");
                        }),
                arguments("resource_access mal forme",
                        (Consumer<Map<String, Object>>) claims -> claims.put("resource_access", "collector-api")),
                arguments("roles mal formes", (Consumer<Map<String, Object>>) claims -> claims.put("resource_access",
                        Map.of("collector-api", Map.of("roles", "contact-annonces")))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("jetonsRefuses")
    void jetonRefuse(String cas, Consumer<Map<String, Object>> ajustement) {
        assertThat(autorise(jeton(ajustement))).isFalse();
    }

    @Test
    void authentificationAutreQuUnJwtRefusee() {
        assertThat(autorise(CONFIGURATION, new AnonymousAuthenticationToken("cle", "anonyme",
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")))).isFalse();
        assertThat(autorise(CONFIGURATION, new TestingAuthenticationToken(CLIENT, null, "ROLE_ADMIN"))).isFalse();
        assertThat(autorise(CONFIGURATION, null)).isFalse();
        // Jeton non authentifie (jamais produit par le serveur de ressources) : refuse.
        assertThat(autorise(CONFIGURATION, new JwtAuthenticationToken(jeton(claims -> { })))).isFalse();
    }

    @Test
    void configurationIncompleteToutEstRefuse() {
        Authentication valide = authentifie(jeton(claims -> { }));

        assertThat(autorise(new ProprietesAccesInterne("", "collector-api", "contact-annonces"), valide)).isFalse();
        assertThat(autorise(new ProprietesAccesInterne(CLIENT, null, "contact-annonces"), valide)).isFalse();
        assertThat(autorise(new ProprietesAccesInterne(CLIENT, "collector-api", " "), valide)).isFalse();
        assertThat(new ProprietesAccesInterne(null, null, null).complete()).isFalse();
        assertThat(CONFIGURATION.complete()).isTrue();
    }
}
