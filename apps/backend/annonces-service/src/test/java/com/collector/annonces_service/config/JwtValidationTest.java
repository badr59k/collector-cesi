package com.collector.annonces_service.config;

import com.collector.annonces_service.controller.AnnonceController;
import com.collector.annonces_service.dto.AnnonceResponse;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Validation reelle des JWT avec le decodeur configure par Spring Boot.
 *
 * <p>Un mini serveur HTTP local joue le role de Keycloak en publiant un JWKS.
 * On configure le service exactement comme en production : un {@code jwk-set-uri}
 * pour recuperer les cles et un {@code issuer-uri} pour verifier le claim "iss".
 * L'audience attendue n'est pas surchargee : c'est celle d'application.properties.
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
    private static final String ROUTE_NON_DECLAREE = "/api/annonces/brouillons";
    /** Audiences d'un jeton Keycloak apres configuration du mapper Audience. */
    private static final List<String> AUDIENCES_KEYCLOAK = List.of("collector-api", "account");

    private static final RSAKey CLE_KEYCLOAK = genererCle();
    private static final RSAKey CLE_PIRATE = genererCle();
    private static final HttpServer SERVEUR_JWKS = demarrerServeurJwks(CLE_KEYCLOAK);

    @Autowired
    private MockMvc mockMvc;

    // Le controleur depend du service ; ces tests ne portent que sur la securite.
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
        return signer(cle, issuer, expiration, claims -> { });
    }

    /** Signe un jeton type Keycloak ; {@code ajustement} modifie ses claims avant signature. */
    private static String signer(RSAKey cle, String issuer, Instant expiration,
            Consumer<Map<String, Object>> ajustement) {
        NimbusJwtEncoder encodeur = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(cle)));
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject("utilisateur-test")
                .audience(AUDIENCES_KEYCLOAK)
                .issuedAt(expiration.minusSeconds(600))
                .expiresAt(expiration)
                .claims(ajustement)
                .build();
        JwsHeader entete = JwsHeader.with(SignatureAlgorithm.RS256).keyId(cle.getKeyID()).build();
        return encodeur.encode(JwtEncoderParameters.from(entete, claims)).getTokenValue();
    }

    // --- Audience : le jeton doit etre destine a collector-api ---
    // Ces tests passent par ROUTE_JETON_REQUIS (configuration de test ci-dessous), qui exige
    // un jeton valide et repond 200 sinon. Le resultat ne depend donc que de la validation
    // du jeton, et non d'un refus par defaut de la route.

    @Test
    void audienceKeycloakCompleteAcceptee() throws Exception {
        String jeton = signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300));

        mockMvc.perform(get(RouteProtegeeDeTest.ROUTE_JETON_REQUIS).header("Authorization", "Bearer " + jeton))
                .andExpect(status().isOk());
    }

    @Test
    void audienceCollectorApiSeuleAcceptee() throws Exception {
        String jeton = signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300),
                claims -> claims.put(JwtClaimNames.AUD, List.of("collector-api")));

        mockMvc.perform(get(RouteProtegeeDeTest.ROUTE_JETON_REQUIS).header("Authorization", "Bearer " + jeton))
                .andExpect(status().isOk());
    }

    @Test
    void audienceAccountSeuleRefusee() throws Exception {
        String jeton = signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300),
                claims -> claims.put(JwtClaimNames.AUD, List.of("account")));

        mockMvc.perform(get(RouteProtegeeDeTest.ROUTE_JETON_REQUIS).header("Authorization", "Bearer " + jeton))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", containsString("invalid_token")));
    }

    @Test
    void audienceAbsenteRefusee() throws Exception {
        String jeton = signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300),
                claims -> claims.remove(JwtClaimNames.AUD));

        mockMvc.perform(get(RouteProtegeeDeTest.ROUTE_JETON_REQUIS).header("Authorization", "Bearer " + jeton))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", containsString("invalid_token")));
    }

    @Test
    void audienceAccountSeuleRefuseeParLaChaineDeProduction() throws Exception {
        // Meme decodeur cote production : le jeton est rejete avant l'autorisation,
        // y compris sur une route publique qui repondrait 200 sans jeton.
        String jeton = signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300),
                claims -> claims.put(JwtClaimNames.AUD, List.of("account")));

        mockMvc.perform(get("/api/annonces").header("Authorization", "Bearer " + jeton))
                .andExpect(status().isUnauthorized());
    }

    // --- Identite du vendeur : claim "sub" obligatoire ---

    @Test
    void jetonSansSubRefuse() throws Exception {
        String jeton = signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300),
                claims -> claims.remove(JwtClaimNames.SUB));

        mockMvc.perform(get(RouteProtegeeDeTest.ROUTE_JETON_REQUIS).header("Authorization", "Bearer " + jeton))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", containsString("invalid_token")));
    }

    // --- Creation d'annonce avec un vrai jeton Keycloak signe ---

    private static final String ANNONCE_VALIDE =
            "{\"titre\":\"Game Boy DMG-01\",\"description\":\"Console de 1989\",\"prix\":140.00}";

    @Test
    void jetonSellerCreeUneAnnoncePourSonSub() throws Exception {
        when(annonceService.creerAnnonce(any(), eq("utilisateur-test"))).thenReturn(new AnnonceResponse(
                12L, "Game Boy DMG-01", "Console de 1989", new BigDecimal("140.00"), "EN_ATTENTE"));
        String jeton = signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300), roles("SELLER"));

        mockMvc.perform(post("/api/annonces").contentType(MediaType.APPLICATION_JSON).content(ANNONCE_VALIDE)
                        .header("Authorization", "Bearer " + jeton))
                .andExpect(status().isCreated())
                .andExpect(content().json("{\"statut\":\"EN_ATTENTE\"}"));
    }

    @Test
    void jetonBuyerNePeutPasCreerDAnnonce() throws Exception {
        String jeton = signer(CLE_KEYCLOAK, ISSUER, Instant.now().plusSeconds(300), roles("BUYER"));

        mockMvc.perform(post("/api/annonces").contentType(MediaType.APPLICATION_JSON).content(ANNONCE_VALIDE)
                        .header("Authorization", "Bearer " + jeton))
                .andExpect(status().isForbidden());
        verifyNoInteractions(annonceService);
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

    private static Consumer<Map<String, Object>> roles(String... roles) {
        return claims -> claims.put("realm_access", Map.of("roles", List.of(roles)));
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

    /**
     * Configuration propre aux tests : une route qui exige seulement un jeton valide.
     *
     * <p>Elle n'existe que dans les tests et n'ouvre aucune route en production.
     * Sa chaine reutilise le {@code JwtDecoder} de Spring Boot (issuer, audience, signature,
     * expiration) et le convertisseur de roles de {@link SecurityConfig}.
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class RouteProtegeeDeTest {

        static final String ROUTE_JETON_REQUIS = "/test/jeton-requis";

        @Bean
        @Order(Ordered.HIGHEST_PRECEDENCE)
        SecurityFilterChain chaineRouteJetonRequis(HttpSecurity http,
                JwtAuthenticationConverter jwtAuthenticationConverter) throws Exception {
            http
                .securityMatcher(ROUTE_JETON_REQUIS)
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                    .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
            return http.build();
        }

        @Bean
        RouterFunction<ServerResponse> routeJetonRequis() {
            return RouterFunctions.route()
                    .GET(ROUTE_JETON_REQUIS, requete -> ServerResponse.ok().body("jeton accepte"))
                    .build();
        }
    }
}
