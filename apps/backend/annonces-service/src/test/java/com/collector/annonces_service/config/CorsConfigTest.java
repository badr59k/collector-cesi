package com.collector.annonces_service.config;

import com.collector.annonces_service.controller.AnnonceController;
import com.collector.annonces_service.service.AnnonceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Politique CORS de l'API, testee a travers la vraie chaine de securite.
 *
 * <p>Les origines utilisees sont les valeurs par defaut d'application.properties.
 */
@WebMvcTest(AnnonceController.class)
@Import(SecurityConfig.class)
class CorsConfigTest {

    private static final String VITE = "http://localhost:5173";
    private static final String FRONT_KUBERNETES = "http://localhost:8081";
    private static final String ORIGINE_INTERDITE = "https://site-malveillant.example";

    @Autowired
    private MockMvc mockMvc;

    // Le controleur depend du service ; ces tests ne portent que sur la securite.
    @MockitoBean
    private AnnonceService annonceService;

    // --- Requetes reelles ---

    @ParameterizedTest
    @ValueSource(strings = {VITE, FRONT_KUBERNETES})
    void origineAutoriseeRecoitLesEnTetesCors(String origine) throws Exception {
        mockMvc.perform(get("/api/annonces").header("Origin", origine))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", origine))
                // Aucun cookie accepte : l'en-tete credentials n'est jamais envoye.
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
    }

    @Test
    void origineInterditeRefusee() throws Exception {
        mockMvc.perform(get("/api/annonces").header("Origin", ORIGINE_INTERDITE))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void appelSansOrigineNonConcerneParCors() throws Exception {
        // curl, sondes Kubernetes, appels serveur a serveur : pas d'en-tete Origin.
        mockMvc.perform(get("/api/annonces"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    // --- Preflight OPTIONS ---

    @Test
    void preflightAvecAuthorizationAccepte() throws Exception {
        mockMvc.perform(options("/api/annonces")
                        .header("Origin", VITE)
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "authorization"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", VITE))
                .andExpect(header().string("Access-Control-Allow-Headers", containsString("authorization")))
                .andExpect(header().string("Access-Control-Max-Age", "3600"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    void preflightDesMethodesDuFuturCrudAccepte(String methode) throws Exception {
        mockMvc.perform(options("/api/annonces/42")
                        .header("Origin", VITE)
                        .header("Access-Control-Request-Method", methode)
                        .header("Access-Control-Request-Headers", "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Methods", containsString(methode)));
    }

    @Test
    void preflightDOrigineInterditeRefuse() throws Exception {
        mockMvc.perform(options("/api/annonces")
                        .header("Origin", ORIGINE_INTERDITE)
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void preflightAvecEnTeteNonAutoriseRefuse() throws Exception {
        mockMvc.perform(options("/api/annonces")
                        .header("Origin", VITE)
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "x-autre-en-tete"))
                .andExpect(status().isForbidden());
    }

    @Test
    void preflightAvecMethodeNonAutoriseeRefuse() throws Exception {
        mockMvc.perform(options("/api/annonces")
                        .header("Origin", VITE)
                        .header("Access-Control-Request-Method", "TRACE"))
                .andExpect(status().isForbidden());
    }

    @Test
    void corsLimiteAuxRoutesApi() throws Exception {
        // Actuator n'a pas de politique CORS : aucun en-tete d'autorisation n'est renvoye.
        mockMvc.perform(options("/actuator/health")
                        .header("Origin", VITE)
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    // --- Aucune regression d'autorisation ---

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    void origineAutoriseeNOuvrePasLesRoutesProtegees(String methode) throws Exception {
        // Le preflight passe, mais la vraie requete reste soumise a l'authentification.
        mockMvc.perform(request(HttpMethod.valueOf(methode), "/api/annonces/1").header("Origin", VITE))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void origineAutoriseeAvecJetonNOuvrePasUneRouteNonDeclaree() throws Exception {
        mockMvc.perform(get("/api/annonces/brouillons").header("Origin", VITE).with(jwt()))
                .andExpect(status().isForbidden());
    }

    // --- Configuration ---

    @Test
    void jokerRefuseAuDemarrage() {
        SecurityConfig configuration = new SecurityConfig();

        assertThatThrownBy(() -> configuration.corsConfigurationSource(new String[] {"*"}))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> configuration.corsConfigurationSource(new String[] {"https://*.example"}))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> configuration.corsConfigurationSource(new String[] {" "}))
                .isInstanceOf(IllegalStateException.class);
    }
}
