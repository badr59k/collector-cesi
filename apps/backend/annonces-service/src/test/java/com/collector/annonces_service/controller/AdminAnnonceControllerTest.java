package com.collector.annonces_service.controller;

import com.collector.annonces_service.config.SecurityConfig;
import com.collector.annonces_service.dto.AnnonceResponse;
import com.collector.annonces_service.security.RoleCollector;
import com.collector.annonces_service.service.AnnonceIntrouvableException;
import com.collector.annonces_service.service.AutoModerationInterditeException;
import com.collector.annonces_service.service.ModerationAnnonceService;
import com.collector.annonces_service.service.TransitionStatutInterditeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Routes de moderation a travers la vraie chaine de securite : role ADMIN, identite du
 * moderateur et traduction des erreurs. Le service est simule ; les transitions en base sont
 * couvertes par AdminAnnonceIntegrationTest et ModerationConcurrenteIntegrationTest.
 */
@WebMvcTest(AdminAnnonceController.class)
@Import(SecurityConfig.class)
class AdminAnnonceControllerTest {

    private static final String ADMIN = "a0000000-0000-4000-8000-000000000001";
    private static final String EN_ATTENTE = "/api/admin/annonces/en-attente";
    private static final String APPROUVER = "/api/admin/annonces/12/approuver";
    private static final String REFUSER = "/api/admin/annonces/12/refuser";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ModerationAnnonceService moderationAnnonceService;

    private static RequestPostProcessor en(RoleCollector role) {
        return jwt().jwt(j -> j.subject(ADMIN)).authorities(role.autorite());
    }

    private static MockHttpServletRequestBuilder requete(String route) {
        return EN_ATTENTE.equals(route) ? get(route) : post(route);
    }

    private static AnnonceResponse annonce(String statut) {
        return new AnnonceResponse(12L, "Game Boy DMG-01", "Console de 1989", new BigDecimal("140.00"), statut);
    }

    // --- Authentification et roles ---

    @ParameterizedTest
    @ValueSource(strings = {EN_ATTENTE, APPROUVER, REFUSER})
    void sansJetonRefuseAvec401(String route) throws Exception {
        mockMvc.perform(requete(route))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(moderationAnnonceService);
    }

    @ParameterizedTest
    @ValueSource(strings = {EN_ATTENTE, APPROUVER, REFUSER})
    void vendeurRefuseAvec403(String route) throws Exception {
        // Un vendeur ne peut ni consulter la file de moderation ni approuver (meme sa propre annonce).
        mockMvc.perform(requete(route).with(en(RoleCollector.SELLER)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(moderationAnnonceService);
    }

    @ParameterizedTest
    @ValueSource(strings = {EN_ATTENTE, APPROUVER, REFUSER})
    void acheteurRefuseAvec403(String route) throws Exception {
        mockMvc.perform(requete(route).with(en(RoleCollector.BUYER)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(moderationAnnonceService);
    }

    @ParameterizedTest
    @ValueSource(strings = {EN_ATTENTE, APPROUVER, REFUSER})
    void utilisateurSansRoleCollectorRefuseAvec403(String route) throws Exception {
        mockMvc.perform(requete(route).with(jwt()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(moderationAnnonceService);
    }

    // --- Liste ---

    @Test
    void listeVideRenvoieTableauVide() throws Exception {
        when(moderationAnnonceService.listerEnAttente()).thenReturn(List.of());

        mockMvc.perform(get(EN_ATTENTE).with(en(RoleCollector.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("[]"));
    }

    @Test
    void listeDesAnnoncesEnAttenteSansVendeur() throws Exception {
        when(moderationAnnonceService.listerEnAttente()).thenReturn(List.of(annonce("EN_ATTENTE")));

        mockMvc.perform(get(EN_ATTENTE).with(en(RoleCollector.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(12))
                .andExpect(jsonPath("$[0].statut").value("EN_ATTENTE"))
                .andExpect(jsonPath("$[0].vendeurId").doesNotExist());
    }

    // --- Decisions ---

    @Test
    void adminApprouveAvec200() throws Exception {
        when(moderationAnnonceService.approuver(12L, ADMIN)).thenReturn(annonce("PUBLIEE"));

        mockMvc.perform(post(APPROUVER).with(en(RoleCollector.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(12))
                .andExpect(jsonPath("$.statut").value("PUBLIEE"));

        verify(moderationAnnonceService).approuver(12L, ADMIN);
    }

    @Test
    void adminRefuseAvec200() throws Exception {
        when(moderationAnnonceService.refuser(12L, ADMIN)).thenReturn(annonce("REFUSEE"));

        mockMvc.perform(post(REFUSER).with(en(RoleCollector.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statut").value("REFUSEE"));

        verify(moderationAnnonceService).refuser(12L, ADMIN);
    }

    @Test
    void statutFourniParLeClientIgnore() throws Exception {
        when(moderationAnnonceService.refuser(12L, ADMIN)).thenReturn(annonce("REFUSEE"));

        // Le corps n'est pas lu : refuser reste un refus, quel que soit le statut envoye.
        mockMvc.perform(post(REFUSER).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"statut\":\"PUBLIEE\",\"vendeurId\":\"pirate\"}")
                        .with(en(RoleCollector.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statut").value("REFUSEE"));

        verify(moderationAnnonceService).refuser(12L, ADMIN);
    }

    // --- Erreurs ---

    @Test
    void annonceInexistanteRenvoie404() throws Exception {
        when(moderationAnnonceService.approuver(anyLong(), anyString()))
                .thenThrow(new AnnonceIntrouvableException(12L));

        mockMvc.perform(post(APPROUVER).with(en(RoleCollector.ADMIN)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Annonce introuvable"));
    }

    @Test
    void transitionInterditeRenvoie409() throws Exception {
        when(moderationAnnonceService.refuser(anyLong(), anyString()))
                .thenThrow(new TransitionStatutInterditeException(12L));

        mockMvc.perform(post(REFUSER).with(en(RoleCollector.ADMIN)))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Transition de statut interdite"));
    }

    @Test
    void autoModerationRenvoie403() throws Exception {
        when(moderationAnnonceService.approuver(anyLong(), anyString()))
                .thenThrow(new AutoModerationInterditeException(12L));

        mockMvc.perform(post(APPROUVER).with(en(RoleCollector.ADMIN)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Moderation interdite"));
    }

    // --- Perimetre : tout le reste reste ferme, meme pour un administrateur ---

    @Test
    void autresMethodesEtRoutesFermees() throws Exception {
        RoleCollector role = RoleCollector.ADMIN;
        mockMvc.perform(get(APPROUVER).with(en(role))).andExpect(status().isForbidden());
        mockMvc.perform(put(APPROUVER).with(en(role))).andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/admin/annonces/12").with(en(role))).andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/admin/annonces/12").with(en(role))).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/annonces/12/publier").with(en(role))).andExpect(status().isForbidden());
        mockMvc.perform(post(EN_ATTENTE).with(en(role))).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/annonces/abc/approuver").with(en(role))).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/annonces/1234567890123456789/approuver").with(en(role)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(moderationAnnonceService);
    }
}
