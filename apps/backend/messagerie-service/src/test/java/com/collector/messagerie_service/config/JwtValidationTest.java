package com.collector.messagerie_service.config;

import com.collector.messagerie_service.controller.ConversationController;
import com.collector.messagerie_service.dto.PageReponse;
import com.collector.messagerie_service.service.MessagerieService;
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

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Validation reelle des JWT des utilisateurs par le decodeur configure par Spring Boot, avec la
 * configuration d'application.properties (issuer, audience collector-api, sub obligatoire). Un
 * mini serveur HTTP local joue le role de Keycloak en publiant un JWKS.
 */
@WebMvcTest(ConversationController.class)
@Import(SecurityConfig.class)
class JwtValidationTest {

    private static final String ISSUER = "http://keycloak.test/realms/collector";
    private static final String SUJET = "acheteur-test";
    private static final RSAKey CLE_KEYCLOAK = genererCle();
    private static final RSAKey CLE_PIRATE = genererCle();
    private static final HttpServer SERVEUR_JWKS = demarrerServeurJwks(CLE_KEYCLOAK);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MessagerieService messagerieService;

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

    private ResultActions lister(String jeton) throws Exception {
        return mockMvc.perform(get("/api/conversations").header("Authorization", "Bearer " + jeton));
    }

    @Test
    void jetonValideDUnAcheteurAccepteAvecSonSub() throws Exception {
        when(messagerieService.listerConversations(SUJET, 0, 20)).thenReturn(new PageReponse<>(List.of(), 0, 20, 0, 0));

        lister(signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300), roles("BUYER"))).andExpect(status().isOk());
    }

    @Test
    void jetonValideSansRoleCollectorRefuse() throws Exception {
        lister(signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300), claims -> { })).andExpect(status().isForbidden());

        verifyNoInteractions(messagerieService);
    }

    @Test
    void jetonDUnAutreIssuerRejete() throws Exception {
        lister(signer(CLE_KEYCLOAK, "http://autre-keycloak.test/realms/collector", Instant.now().plusSeconds(300), roles("BUYER")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void jetonSigneParUneAutreCleRejete() throws Exception {
        lister(signer(CLE_PIRATE, ISSUER, Instant.now().plusSeconds(300), roles("BUYER"))).andExpect(status().isUnauthorized());
    }

    @Test
    void jetonExpireRejete() throws Exception {
        lister(signer(CLE_KEYCLOAK, ISSUER, Instant.now().minusSeconds(300), roles("BUYER"))).andExpect(status().isUnauthorized());
    }

    @Test
    void jetonDestineAUnAutreServiceRejete() throws Exception {
        lister(signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300),
                roles("BUYER").andThen(claims -> claims.put(JwtClaimNames.AUD, List.of("account")))))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", containsString("invalid_token")));
    }

    @Test
    void jetonSansSubRejete() throws Exception {
        lister(signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300),
                roles("BUYER").andThen(claims -> claims.remove(JwtClaimNames.SUB))))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(messagerieService);
    }

    private static Consumer<Map<String, Object>> roles(String... roles) {
        return claims -> claims.put("realm_access", Map.of("roles", List.of(roles)));
    }

    /** Signe un jeton type Keycloak ; {@code ajustement} modifie ses claims avant signature. */
    private static String signer(RSAKey cle, String issuer, Instant expiration, Consumer<Map<String, Object>> ajustement) {
        NimbusJwtEncoder encodeur = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(cle)));
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(SUJET)
                .audience(List.of("collector-api", "account"))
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
