package com.collector.annonces_service.controller;

import com.collector.annonces_service.config.SecurityConfig;
import com.collector.annonces_service.dto.AnnonceResponse;
import com.collector.annonces_service.security.RoleCollector;
import com.collector.annonces_service.service.AnnonceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/annonces/mes-annonces a travers la vraie chaine de securite : roles, identite du
 * vendeur (claim "sub") et absence de conflit avec les routes publiques. Le service est simule ;
 * le filtrage en base est couvert par MesAnnoncesIntegrationTest.
 */
@WebMvcTest(AnnonceController.class)
@Import(SecurityConfig.class)
class MesAnnoncesControllerTest {

    private static final String MES_ANNONCES = "/api/annonces/mes-annonces";
    private static final String VENDEUR = "6f1c2d3e-0000-4000-8000-00000000abcd";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AnnonceService annonceService;

    private static RequestPostProcessor en(String sub, RoleCollector role) {
        return jwt().jwt(j -> j.subject(sub)).authorities(role.autorite());
    }

    // --- Authentification et roles ---

    @Test
    void sansJetonRefuseAvec401() throws Exception {
        mockMvc.perform(get(MES_ANNONCES))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(annonceService);
    }

    @Test
    void acheteurRefuseAvec403() throws Exception {
        mockMvc.perform(get(MES_ANNONCES).with(en(VENDEUR, RoleCollector.BUYER)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }

    @Test
    void utilisateurSansRoleCollectorRefuseAvec403() throws Exception {
        mockMvc.perform(get(MES_ANNONCES).with(jwt().jwt(j -> j.subject(VENDEUR))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }

    // --- Succes : le service recoit le "sub" du JWT ---

    @ParameterizedTest
    @EnumSource(value = RoleCollector.class, names = {"SELLER", "ADMIN"})
    void vendeurOuAdminRecoitSesAnnonces(RoleCollector role) throws Exception {
        when(annonceService.listerMesAnnonces(VENDEUR)).thenReturn(List.of(
                new AnnonceResponse(9L, "Refusee", "Description", new BigDecimal("10.00"), "REFUSEE"),
                new AnnonceResponse(4L, "En attente", "Description", new BigDecimal("150.00"), "EN_ATTENTE")));

        mockMvc.perform(get(MES_ANNONCES).with(en(VENDEUR, role)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(9))
                .andExpect(jsonPath("$[0].statut").value("REFUSEE"))
                .andExpect(jsonPath("$[1].statut").value("EN_ATTENTE"))
                .andExpect(jsonPath("$[0].vendeurId").doesNotExist());

        verify(annonceService).listerMesAnnonces(VENDEUR);
    }

    @Test
    void listeVideRenvoieTableauVide() throws Exception {
        when(annonceService.listerMesAnnonces(VENDEUR)).thenReturn(List.of());

        mockMvc.perform(get(MES_ANNONCES).with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test
    void chaqueSubObtientSesPropresAnnonces() throws Exception {
        when(annonceService.listerMesAnnonces("vendeur-a")).thenReturn(List.of(
                new AnnonceResponse(1L, "Annonce de A", "Description", new BigDecimal("10.00"), "PUBLIEE")));
        when(annonceService.listerMesAnnonces("vendeur-b")).thenReturn(List.of());

        mockMvc.perform(get(MES_ANNONCES).with(en("vendeur-a", RoleCollector.SELLER)))
                .andExpect(jsonPath("$[0].titre").value("Annonce de A"));
        mockMvc.perform(get(MES_ANNONCES).with(en("vendeur-b", RoleCollector.SELLER)))
                .andExpect(content().json("[]"));
    }

    // --- Pas d'usurpation : seul le JWT designe le vendeur ---

    @Test
    void vendeurIdDeLaRequeteIgnore() throws Exception {
        when(annonceService.listerMesAnnonces(VENDEUR)).thenReturn(List.of());

        mockMvc.perform(get(MES_ANNONCES)
                        .queryParam("vendeurId", "autre-vendeur")
                        .queryParam("sub", "autre-vendeur")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vendeurId\":\"autre-vendeur\"}")
                        .with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isOk());

        verify(annonceService).listerMesAnnonces(VENDEUR);
        verify(annonceService, never()).listerMesAnnonces("autre-vendeur");
    }

    @Test
    void vendeurDansLeCheminNonRoute() throws Exception {
        // Aucune variante de chemin ne permet de designer un autre vendeur.
        mockMvc.perform(get(MES_ANNONCES + "/autre-vendeur").with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }

    // --- Perimetre : seule la lecture est ouverte ---

    @Test
    void autresMethodesFermees() throws Exception {
        mockMvc.perform(post(MES_ANNONCES).with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isForbidden());
        mockMvc.perform(put(MES_ANNONCES).with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(MES_ANNONCES).with(en(VENDEUR, RoleCollector.ADMIN)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }

    // --- Non-regression des routes publiques ---

    @Test
    void routesPubliquesInchangees() throws Exception {
        when(annonceService.listerAnnonces()).thenReturn(List.of());
        when(annonceService.trouverAnnonce(3L)).thenReturn(
                new AnnonceResponse(3L, "Publiee", "Description", new BigDecimal("10.00"), "PUBLIEE"));

        mockMvc.perform(get("/api/annonces")).andExpect(status().isOk()).andExpect(content().json("[]"));
        mockMvc.perform(get("/api/annonces/3")).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(3));
        mockMvc.perform(get("/api/annonces/bonjour")).andExpect(status().isOk());

        verify(annonceService, never()).listerMesAnnonces(anyString());
    }
}
