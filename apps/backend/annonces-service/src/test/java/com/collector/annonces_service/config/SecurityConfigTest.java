package com.collector.annonces_service.config;

import com.collector.annonces_service.controller.AnnonceController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regles d'acces HTTP du service des annonces.
 *
 * <p>Les cas "avec jeton" utilisent {@code jwt()} de spring-security-test :
 * le jeton est injecte comme deja valide, sans appel a Keycloak.
 * La validation reelle des JWT est couverte par {@link JwtValidationTest}.
 */
@WebMvcTest(AnnonceController.class)
@Import(SecurityConfig.class)
class SecurityConfigTest {

    @Autowired
    private MockMvc mockMvc;

    @ParameterizedTest
    @ValueSource(strings = {"/api/annonces", "/api/annonces/bonjour", "/api/annonces/1"})
    void annoncesPubliquesAccessiblesSansJeton(String url) throws Exception {
        mockMvc.perform(get(url))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"})
    void sondesKubernetesNonBloqueesParLaSecurite(String url) throws Exception {
        // Le slice @WebMvcTest ne charge pas Actuator : la route repond 404.
        // Ce qui compte ici, c'est que la securite ne renvoie ni 401 ni 403.
        int statut = mockMvc.perform(get(url)).andReturn().getResponse().getStatus();

        assertThat(statut).isNotIn(401, 403);
    }

    @Test
    void routeNonDeclareeRefuseeSansJeton() throws Exception {
        mockMvc.perform(get("/api/annonces/2"))
                .andExpect(status().isUnauthorized())
                // Spring Security 7 ajoute des parametres (resource_metadata) apres "Bearer".
                .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")));
    }

    @Test
    void ecritureRefuseeSansJeton() throws Exception {
        mockMvc.perform(post("/api/annonces").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/annonces/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void endpointsActuatorAutresQueSanteRefuses() throws Exception {
        mockMvc.perform(get("/actuator/env"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void routeNonDeclareeRefuseeMemeAvecJetonValide() throws Exception {
        // Refus par defaut : etre authentifie ne suffit pas pour une route non declaree.
        mockMvc.perform(get("/api/annonces/2").with(jwt()))
                .andExpect(status().isForbidden());
    }

    @Test
    void annoncesPubliquesAccessiblesAvecJeton() throws Exception {
        mockMvc.perform(get("/api/annonces").with(jwt()))
                .andExpect(status().isOk());
    }

    @Test
    void aucuneSessionHttpCreee() throws Exception {
        var resultat = mockMvc.perform(get("/api/annonces").with(jwt()))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andReturn();

        assertThat(resultat.getRequest().getSession(false)).isNull();
    }
}
