package com.collector.annonces_service.controller;

import com.collector.annonces_service.config.SecurityConfig;
import com.collector.annonces_service.dto.ContactAnnonceResponse;
import com.collector.annonces_service.security.RoleCollector;
import com.collector.annonces_service.service.AnnonceIntrouvableException;
import com.collector.annonces_service.service.AnnonceService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Route interne GET /api/interne/annonces/{id}/contact a travers la vraie chaine de securite.
 * Les jetons simulent les claims reels de Keycloak 26 ; la validation cryptographique des jetons
 * est couverte par AccesInterneJwtTest.
 */
@WebMvcTest(AnnonceInterneController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "collector.interne.messagerie.client-id=collector-messagerie")
class AnnonceInterneControllerTest {

    /** Exemples partages avec messagerie-service : source unique du contrat. */
    static final Path CONTRATS = Path.of("..", "contrats", "annonces-contact");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AnnonceService annonceService;

    /** Jeton client credentials de la messagerie, tel qu'emis par Keycloak ; {@code ajustement} le modifie. */
    static RequestPostProcessor jetonTechnique(Consumer<Map<String, Object>> ajustement) {
        return jwt().jwt(j -> j.subject("5d0c3c87-service-account")
                .claim("azp", "collector-messagerie")
                .claim("client_id", "collector-messagerie")
                .claim("resource_access", Map.of("collector-api", Map.of("roles", List.of("contact-annonces"))))
                .claims(ajustement));
    }

    static RequestPostProcessor jetonTechnique() {
        return jetonTechnique(claims -> { });
    }

    /** Jeton d'utilisateur de l'application web, avec le role realm donne. */
    private static RequestPostProcessor utilisateur(RoleCollector role) {
        return jwt().jwt(j -> j.subject("utilisateur").claim("azp", "collector-frontend")
                        .claim("realm_access", Map.of("roles", List.of(role.name()))))
                .authorities(role.autorite());
    }

    // --- Contrat ---

    @ParameterizedTest
    @ValueSource(strings = {"publiee.json", "en-attente.json", "refusee.json", "sans-vendeur.json"})
    void reponseStrictementIdentiqueAuContratPartage(String exemple) throws Exception {
        String attendu = Files.readString(CONTRATS.resolve(exemple));
        long id = ((Number) JsonPath.read(attendu, "$.annonceId")).longValue();
        when(annonceService.lireContactInterne(id)).thenReturn(new ContactAnnonceResponse(id,
                JsonPath.read(attendu, "$.statut"), JsonPath.read(attendu, "$.vendeurId")));

        mockMvc.perform(get("/api/interne/annonces/" + id + "/contact").with(jetonTechnique()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/json"))
                // Strict : memes champs, memes valeurs, aucun champ en plus (titre, prix, photos...).
                .andExpect(content().json(attendu, JsonCompareMode.STRICT));
    }

    @Test
    void annonceAbsente404() throws Exception {
        when(annonceService.lireContactInterne(99L)).thenThrow(new AnnonceIntrouvableException(99L));

        mockMvc.perform(get("/api/interne/annonces/99/contact").with(jetonTechnique()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Annonce introuvable"));
    }

    // --- Authentification et autorisation ---

    @Test
    void sansJeton401() throws Exception {
        mockMvc.perform(get("/api/interne/annonces/4/contact"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists("WWW-Authenticate"));

        verifyNoInteractions(annonceService);
    }

    @Test
    void jetonMalforme401() throws Exception {
        mockMvc.perform(get("/api/interne/annonces/4/contact").header("Authorization", "Bearer pas-un-jwt"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(annonceService);
    }

    @ParameterizedTest
    @EnumSource(RoleCollector.class)
    void jetonUtilisateurRefuseMemeAdmin(RoleCollector role) throws Exception {
        mockMvc.perform(get("/api/interne/annonces/4/contact").with(utilisateur(role)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }

    @Test
    void jetonTechniqueSansPermission403() throws Exception {
        mockMvc.perform(get("/api/interne/annonces/4/contact")
                        .with(jetonTechnique(claims -> claims.remove("resource_access"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/interne/annonces/4/contact")
                        .with(jetonTechnique(claims -> claims.put("resource_access",
                                Map.of("collector-api", Map.of("roles", List.of("autre-role")))))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }

    @Test
    void permissionAvecUnMauvaisClient403() throws Exception {
        mockMvc.perform(get("/api/interne/annonces/4/contact").with(jetonTechnique(claims -> {
            claims.put("azp", "collector-paiement");
            claims.put("client_id", "collector-paiement");
        }))).andExpect(status().isForbidden());
        // Utilisateur connecte via le client de la messagerie : pas de client_id (pas de client credentials).
        mockMvc.perform(get("/api/interne/annonces/4/contact").with(jetonTechnique(claims -> claims.remove("client_id"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }

    @Test
    void autresMethodesEtRoutesInternesRefusees() throws Exception {
        mockMvc.perform(post("/api/interne/annonces/4/contact").with(jetonTechnique())).andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/interne/annonces/4/contact").with(jetonTechnique())).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/interne/annonces/4").with(jetonTechnique())).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/interne/annonces/abc/contact").with(jetonTechnique())).andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }

    // --- Navigateur ---

    @Test
    void aucunAccesCorsDepuisUnNavigateur() throws Exception {
        // Meme depuis une origine autorisee pour l'API publique.
        mockMvc.perform(options("/api/interne/annonces/4/contact")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "authorization"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
        mockMvc.perform(get("/api/interne/annonces/4/contact").header("Origin", "http://localhost:5173").with(jetonTechnique()))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));

        verifyNoInteractions(annonceService);
    }

    @Test
    void lApiPubliqueGardeSonCors() throws Exception {
        mockMvc.perform(options("/api/annonces")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }
}
