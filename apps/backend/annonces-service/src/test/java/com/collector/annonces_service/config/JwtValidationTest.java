package com.collector.annonces_service.config;

import com.collector.annonces_service.controller.AnnonceController;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Validation reelle des JWT avec le decodeur configure par Spring Boot.
 *
 * <p>Un mini serveur HTTP local joue le role de Keycloak en publiant un JWKS.
 * On configure le service exactement comme en production : un {@code jwk-set-uri}
 * pour recuperer les cles et un {@code issuer-uri} pour verifier le claim "iss".
 *
 * <p>Pour distinguer "jeton accepte" de "jeton rejete" sans endpoint protege,
 * on appelle une route non declaree : jeton valide => 403 (refus par defaut),
 * jeton invalide => 401 (authentification echouee).
 */
@WebMvcTest(AnnonceController.class)
@Import(SecurityConfig.class)
class JwtValidationTest {

    private static final String ISSUER = "http://keycloak.test/realms/collector";
    private static final String KEY_ID = "collector-test";
    private static final String ROUTE_NON_DECLAREE = "/api/annonces/2";

    private static final RSAKey CLE_KEYCLOAK = genererCle();
    private static final RSAKey CLE_PIRATE = genererCle();
    private static final HttpServer SERVEUR_JWKS = demarrerServeurJwks(CLE_KEYCLOAK);

    @Autowired
    private MockMvc mockMvc;

    @DynamicPropertySource
    static void configurerKeycloakDeTest(DynamicPropertyRegistry registry) {
        String jwks = "http://localhost:" + SERVEUR_JWKS.getAddress().getPort() + "/certs";
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> jwks);
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
    }

    @AfterAll
    static void arreterServeurJwks() {
        SERVEUR_JWKS.stop(0);
    }

    @Test
    void jetonValideAccepte() throws Exception {
        String jeton = signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300));

        mockMvc.perform(get(ROUTE_NON_DECLAREE).header("Authorization", "Bearer " + jeton))
                .andExpect(status().isForbidden());
    }

    @Test
    void jetonValideNeBloquePasLesAnnoncesPubliques() throws Exception {
        String jeton = signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300));

        mockMvc.perform(get("/api/annonces").header("Authorization", "Bearer " + jeton))
                .andExpect(status().isOk());
    }

    @Test
    void jetonDUnAutreIssuerRejete() throws Exception {
        String jeton = signer(CLE_KEYCLOAK, "http://autre-keycloak.test/realms/collector",
                Instant.now().plusSeconds(300));

        mockMvc.perform(get(ROUTE_NON_DECLAREE).header("Authorization", "Bearer " + jeton))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void jetonSigneParUneAutreCleRejete() throws Exception {
        String jeton = signer(CLE_PIRATE, ISSUER, Instant.now().plusSeconds(300));

        mockMvc.perform(get(ROUTE_NON_DECLAREE).header("Authorization", "Bearer " + jeton))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void jetonExpireRejete() throws Exception {
        // Expire depuis 5 minutes, au-dela de la tolerance d'horloge par defaut (60 s).
        String jeton = signer(CLE_KEYCLOAK, ISSUER, Instant.now().minusSeconds(300));

        mockMvc.perform(get(ROUTE_NON_DECLAREE).header("Authorization", "Bearer " + jeton))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void jetonMalformeRejeteMemeSurRoutePublique() throws Exception {
        // Comportement Spring Security : un en-tete Bearer invalide est rejete
        // avant l'autorisation, meme si la route est publique.
        mockMvc.perform(get("/api/annonces").header("Authorization", "Bearer pas-un-jwt"))
                .andExpect(status().isUnauthorized());
    }

    private static String signer(RSAKey cle, String issuer, Instant expiration) {
        return signer(cle, issuer, expiration, Map.of());
    }

    private static String signer(RSAKey cle, String issuer, Instant expiration, Map<String, Object> claimsEnPlus) {
        NimbusJwtEncoder encodeur = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(cle)));
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject("utilisateur-test")
                .issuedAt(expiration.minusSeconds(600))
                .expiresAt(expiration)
                .claims(c -> c.putAll(claimsEnPlus))
                .build();
        JwsHeader entete = JwsHeader.with(SignatureAlgorithm.RS256).keyId(cle.getKeyID()).build();
        return encodeur.encode(JwtEncoderParameters.from(entete, claims)).getTokenValue();
    }

    // --- Roles realm Keycloak, de la signature du jeton jusqu'aux autorites Spring ---
    // Ces tests verifient les autorites attribuees, pas des droits CRUD : aucun endpoint
    // protege par role n'existe encore.

    @Test
    void jetonBuyerNeRecoitNiRoleSellerNiRoleAdmin() throws Exception {
        String jeton = signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300), roles("BUYER"));

        mockMvc.perform(get("/api/annonces").header("Authorization", "Bearer " + jeton))
                .andExpect(status().isOk())
                .andExpect(authenticated().withAuthentication(auth -> assertThat(autorites(auth))
                        .contains("ROLE_BUYER")
                        .doesNotContain("ROLE_SELLER", "ROLE_ADMIN")));
    }

    @Test
    void jetonAdminRecoitRoleAdmin() throws Exception {
        String jeton = signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300), roles("ADMIN"));

        mockMvc.perform(get("/api/annonces").header("Authorization", "Bearer " + jeton))
                .andExpect(status().isOk())
                .andExpect(authenticated().withAuthentication(auth -> assertThat(autorites(auth))
                        .contains("ROLE_ADMIN")
                        .doesNotContain("ROLE_BUYER", "ROLE_SELLER")));
    }

    @Test
    void jetonSansRealmAccessNeRecoitAucunRoleCollector() throws Exception {
        String jeton = signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300));

        mockMvc.perform(get("/api/annonces").header("Authorization", "Bearer " + jeton))
                .andExpect(status().isOk())
                .andExpect(authenticated().withAuthentication(auth -> assertThat(autorites(auth))
                        .doesNotContain("ROLE_BUYER", "ROLE_SELLER", "ROLE_ADMIN")));
    }

    private static Map<String, Object> roles(String... roles) {
        return Map.of("realm_access", Map.of("roles", List.of(roles)));
    }

    private static List<String> autorites(Authentication authentification) {
        return authentification.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
    }

    private static RSAKey genererCle() {
        try {
            // Meme identifiant de cle pour les deux : seule la signature les distingue.
            return new RSAKeyGenerator(2048).keyID(KEY_ID).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException("Generation de la cle RSA de test impossible", e);
        }
    }

    private static HttpServer demarrerServeurJwks(RSAKey cle) {
        byte[] jwks = new JWKSet(cle.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        try {
            HttpServer serveur = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            serveur.createContext("/certs", echange -> {
                echange.getResponseHeaders().add("Content-Type", "application/json");
                echange.sendResponseHeaders(200, jwks.length);
                try (OutputStream corps = echange.getResponseBody()) {
                    corps.write(jwks);
                }
            });
            serveur.start();
            return serveur;
        } catch (IOException e) {
            throw new UncheckedIOException("Demarrage du serveur JWKS de test impossible", e);
        }
    }
}
