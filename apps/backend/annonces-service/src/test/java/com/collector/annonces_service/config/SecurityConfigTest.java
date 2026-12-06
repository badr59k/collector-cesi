package com.collector.annonces_service.config;

import com.collector.annonces_service.controller.AnnonceController;
import com.collector.annonces_service.service.AnnonceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.rememberme.RememberMeAuthenticationFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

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

    // Le controleur depend du service ; ces tests ne portent que sur la securite.
    @MockitoBean
    private AnnonceService annonceService;

    @ParameterizedTest
    @ValueSource(strings = {"/api/annonces", "/api/annonces/bonjour", "/api/annonces/1", "/api/annonces/42"})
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
        mockMvc.perform(get("/api/annonces/brouillons"))
                .andExpect(status().isUnauthorized())
                // Spring Security 7 ajoute des parametres (resource_metadata) apres "Bearer".
                .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/annonces/abc", "/api/annonces/1x", "/api/annonces/1234567890123456789"})
    void detailNonNumeriqueOuTropLongNonOuvert(String url) throws Exception {
        // Seuls les identifiants numeriques (1 a 18 chiffres) sont publics.
        mockMvc.perform(get(url))
                .andExpect(status().isUnauthorized());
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
        mockMvc.perform(get("/api/annonces/brouillons").with(jwt()))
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

    // --- Invariants qui justifient la desactivation de CSRF (voir SecurityConfig) ---

    @Test
    void sessionHttpIgnoreePourLAuthentification() throws Exception {
        // Simule une requete forgee par un site tiers : le navigateur joint le cookie de
        // session de la victime, mais aucun en-tete Authorization. Si la session etait lue,
        // la requete serait authentifiee (403 sur cette route non declaree) ; elle doit
        // rester anonyme (401).
        MockHttpSession sessionVictime = new MockHttpSession();
        sessionVictime.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(new TestingAuthenticationToken("victime", null, "ROLE_USER")));

        mockMvc.perform(get("/api/annonces/brouillons").session(sessionVictime))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aucunMecanismeDAuthentificationParCookieOuBasic(@Autowired SecurityFilterChain chaine) {
        assertThat(chaine.getFilters())
                .noneMatch(BasicAuthenticationFilter.class::isInstance)
                .noneMatch(UsernamePasswordAuthenticationFilter.class::isInstance)
                .noneMatch(RememberMeAuthenticationFilter.class::isInstance);
    }

    // --- Autorites issues du JWT ---

    @Test
    void convertisseurBrancheConserveLesScopesEtAjouteLesRolesRealm(
            @Autowired JwtAuthenticationConverter convertisseur) {
        Jwt jwt = Jwt.withTokenValue("jeton")
                .header("alg", "RS256")
                .subject("utilisateur-test")
                .claim("scope", "openid profile")
                .claim("realm_access", Map.of("roles", List.of("SELLER")))
                .build();

        assertThat(convertisseur.convert(jwt).getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .contains("SCOPE_openid", "SCOPE_profile", "ROLE_SELLER")
                .doesNotContain("ROLE_BUYER", "ROLE_ADMIN");
    }
}
