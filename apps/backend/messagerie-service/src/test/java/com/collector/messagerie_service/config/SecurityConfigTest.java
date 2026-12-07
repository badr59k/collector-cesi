package com.collector.messagerie_service.config;

import com.collector.messagerie_service.controller.ConversationController;
import com.collector.messagerie_service.dto.PageReponse;
import com.collector.messagerie_service.security.RoleCollector;
import com.collector.messagerie_service.service.MessagerieService;
import org.junit.jupiter.api.Test;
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
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regles d'acces HTTP communes du service : refus par defaut, API sans etat, CORS explicite.
 * Les droits par route sont couverts par ConversationControllerTest, la validation reelle des
 * JWT par JwtValidationTest.
 */
@WebMvcTest(ConversationController.class)
@Import(SecurityConfig.class)
class SecurityConfigTest {

    private static final String VITE = "http://localhost:5173";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MessagerieService messagerieService;

    private void aucuneConversation() {
        when(messagerieService.listerConversations("acheteur", 0, 20)).thenReturn(new PageReponse<>(List.of(), 0, 20, 0, 0));
    }

    @Test
    void routeNonDeclareeRefusee() throws Exception {
        mockMvc.perform(get("/api/conversations/brouillons"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")));
        mockMvc.perform(get("/api/conversations/brouillons").with(jwt())).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/annonces")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }

    @Test
    void sondesKubernetesNonBloqueesParLaSecurite() throws Exception {
        // Le slice @WebMvcTest ne charge pas Actuator : seul compte l'absence de 401 et 403.
        int statut = mockMvc.perform(get("/actuator/health/readiness")).andReturn().getResponse().getStatus();

        assertThat(statut).isNotIn(401, 403);
    }

    @Test
    void aucuneSessionHttpCreee() throws Exception {
        aucuneConversation();

        var resultat = mockMvc.perform(get("/api/conversations")
                        .with(jwt().jwt(j -> j.subject("acheteur")).authorities(RoleCollector.BUYER.autorite())))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andReturn();

        assertThat(resultat.getRequest().getSession(false)).isNull();
    }

    @Test
    void sessionHttpIgnoreePourLAuthentification() throws Exception {
        // Requete forgee par un site tiers : cookie de session, sans en-tete Authorization.
        MockHttpSession sessionVictime = new MockHttpSession();
        sessionVictime.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(new TestingAuthenticationToken("victime", null, "ROLE_BUYER")));

        mockMvc.perform(get("/api/conversations").session(sessionVictime)).andExpect(status().isUnauthorized());
    }

    @Test
    void aucunMecanismeDAuthentificationParCookieOuBasic(@Autowired SecurityFilterChain chaine) {
        assertThat(chaine.getFilters())
                .noneMatch(BasicAuthenticationFilter.class::isInstance)
                .noneMatch(UsernamePasswordAuthenticationFilter.class::isInstance)
                .noneMatch(RememberMeAuthenticationFilter.class::isInstance);
    }

    @Test
    void convertisseurBrancheConserveLesScopesEtAjouteLesRolesRealm(@Autowired JwtAuthenticationConverter convertisseur) {
        Jwt jwt = Jwt.withTokenValue("jeton").header("alg", "RS256").subject("utilisateur-test")
                .claim("scope", "openid profile")
                .claim("realm_access", Map.of("roles", List.of("BUYER")))
                .build();

        assertThat(convertisseur.convert(jwt).getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .contains("SCOPE_openid", "SCOPE_profile", "ROLE_BUYER")
                .doesNotContain("ROLE_SELLER", "ROLE_ADMIN");
    }

    // --- CORS ---

    @Test
    void preflightDUneOrigineAutoriseeSansCookie() throws Exception {
        mockMvc.perform(options("/api/conversations/11/messages")
                        .header("Origin", VITE)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", VITE))
                .andExpect(header().string("Access-Control-Allow-Headers", containsString("authorization")))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
    }

    @Test
    void origineInterditeRefusee() throws Exception {
        mockMvc.perform(options("/api/conversations")
                        .header("Origin", "https://site-malveillant.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
