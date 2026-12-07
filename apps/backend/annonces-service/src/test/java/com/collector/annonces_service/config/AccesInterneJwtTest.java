package com.collector.annonces_service.config;

import com.collector.annonces_service.controller.AnnonceInterneController;
import com.collector.annonces_service.dto.ContactAnnonceResponse;
import com.collector.annonces_service.service.AnnonceService;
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
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Route interne avec la validation reelle des JWT (decodeur configure par Spring Boot, JWKS local
 * jouant Keycloak) : signature, "iss", expiration et audience sont verifies comme sur les autres
 * routes, AVANT le controle du client technique et du role dedie.
 */
@WebMvcTest(AnnonceInterneController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "collector.interne.messagerie.client-id=collector-messagerie")
class AccesInterneJwtTest {

    private static final String ISSUER = "http://keycloak.test/realms/collector";
    private static final RSAKey CLE_KEYCLOAK = genererCle();
    private static final RSAKey CLE_PIRATE = genererCle();
    private static final HttpServer SERVEUR_JWKS = demarrerServeurJwks(CLE_KEYCLOAK);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AnnonceService annonceService;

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

    private ResultActions lireContact(String jeton) throws Exception {
        return mockMvc.perform(get("/api/interne/annonces/4/contact").header("Authorization", "Bearer " + jeton));
    }

    /**
     * Claims d'un jeton client credentials de Keycloak 26 pour le client collector-messagerie :
     * azp, client_id (scope service_account), role client dans resource_access, audience resolue.
     */
    private static Consumer<Map<String, Object>> technique() {
        return claims -> {
            claims.put("azp", "collector-messagerie");
            claims.put("client_id", "collector-messagerie");
            claims.put("preferred_username", "service-account-collector-messagerie");
            claims.put("resource_access", Map.of("collector-api", Map.of("roles", List.of("contact-annonces"))));
        };
    }

    @Test
    void jetonTechniqueSigneParKeycloakAccepte() throws Exception {
        when(annonceService.lireContactInterne(4L)).thenReturn(new ContactAnnonceResponse(4L, "PUBLIEE", "vendeur-sub"));

        lireContact(signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300), technique())).andExpect(status().isOk());
    }

    @Test
    void jetonTechniqueSigneParUneAutreCleRejete() throws Exception {
        lireContact(signer(CLE_PIRATE, ISSUER, Instant.now().plusSeconds(300), technique())).andExpect(status().isUnauthorized());
        verifyNoInteractions(annonceService);
    }

    @Test
    void jetonTechniqueExpireRejete() throws Exception {
        lireContact(signer(CLE_KEYCLOAK, ISSUER, Instant.now().minusSeconds(300), technique())).andExpect(status().isUnauthorized());
        verifyNoInteractions(annonceService);
    }

    @Test
    void jetonTechniqueDUnAutreIssuerRejete() throws Exception {
        lireContact(signer(CLE_KEYCLOAK, "http://autre-keycloak.test/realms/collector", Instant.now().plusSeconds(300), technique()))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(annonceService);
    }

    @Test
    void jetonTechniqueSansAudienceDeLApiRejete() throws Exception {
        lireContact(signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300),
                technique().andThen(claims -> claims.put(JwtClaimNames.AUD, List.of("account")))))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(annonceService);
    }

    @Test
    void jetonAdministrateurSigneParKeycloakRefuse() throws Exception {
        lireContact(signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300), claims -> {
            claims.put("azp", "collector-frontend");
            claims.put("realm_access", Map.of("roles", List.of("ADMIN", "BUYER", "SELLER")));
        })).andExpect(status().isForbidden());
        verifyNoInteractions(annonceService);
    }

    /** Signe un jeton type Keycloak ; {@code ajustement} complete ses claims avant signature. */
    private static String signer(RSAKey cle, String issuer, Instant expiration, Consumer<Map<String, Object>> ajustement) {
        NimbusJwtEncoder encodeur = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(cle)));
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject("5d0c3c87-service-account")
                .audience(List.of("collector-api"))
                .issuedAt(expiration.minusSeconds(600))
                .expiresAt(expiration)
                .claims(ajustement)
                .build();
        JwsHeader entete = JwsHeader.with(SignatureAlgorithm.RS256).keyId(cle.getKeyID()).build();
        return encodeur.encode(JwtEncoderParameters.from(entete, claims)).getTokenValue();
    }

    private static RSAKey genererCle() {
        try {
            // Meme identifiant de cle pour les deux : seule la signature les distingue.
            return new RSAKeyGenerator(2048).keyID("collector-test").generate();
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
