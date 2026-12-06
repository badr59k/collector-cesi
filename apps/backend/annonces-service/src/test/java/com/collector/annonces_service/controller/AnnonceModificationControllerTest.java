package com.collector.annonces_service.controller;

import com.collector.annonces_service.config.SecurityConfig;
import com.collector.annonces_service.dto.AnnonceRequest;
import com.collector.annonces_service.dto.AnnonceResponse;
import com.collector.annonces_service.security.RoleCollector;
import com.collector.annonces_service.service.AnnonceIntrouvableException;
import com.collector.annonces_service.service.AnnonceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PUT et DELETE /api/annonces/{id} a travers la vraie chaine de securite : roles, identite du
 * vendeur, validation et traduction des erreurs. Le service est simule ; le controle de
 * propriete en base est couvert par AnnonceModificationIntegrationTest.
 */
@WebMvcTest(AnnonceController.class)
@Import(SecurityConfig.class)
class AnnonceModificationControllerTest {

    private static final String VENDEUR = "6f1c2d3e-0000-4000-8000-00000000abcd";
    private static final String ANNONCE_VALIDE =
            "{\"titre\":\"Game Boy DMG-01\",\"description\":\"Console de 1989\",\"prix\":150.00}";
    private static final AnnonceRequest REQUETE_VALIDE =
            new AnnonceRequest("Game Boy DMG-01", "Console de 1989", new BigDecimal("150.00"));
    private static final AnnonceResponse ANNONCE_MODIFIEE = new AnnonceResponse(
            12L, "Game Boy DMG-01", "Console de 1989", new BigDecimal("150.00"), "EN_ATTENTE");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AnnonceService annonceService;

    private static MockHttpServletRequestBuilder modifier(String json) {
        return put("/api/annonces/12").contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private static MockHttpServletRequestBuilder supprimer() {
        return delete("/api/annonces/12");
    }

    // --- Authentification et roles ---

    @Test
    void modificationSansJetonRefuseeAvec401() throws Exception {
        mockMvc.perform(modifier(ANNONCE_VALIDE))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(annonceService);
    }

    @Test
    void suppressionSansJetonRefuseeAvec401() throws Exception {
        mockMvc.perform(supprimer())
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(annonceService);
    }

    @Test
    void modificationParAcheteurRefuseeAvec403() throws Exception {
        mockMvc.perform(modifier(ANNONCE_VALIDE)
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(RoleCollector.BUYER.autorite())))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }

    @Test
    void suppressionParAcheteurRefuseeAvec403() throws Exception {
        mockMvc.perform(supprimer()
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(RoleCollector.BUYER.autorite())))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }

    @Test
    void utilisateurSansRoleCollectorRefuseAvec403() throws Exception {
        mockMvc.perform(modifier(ANNONCE_VALIDE).with(jwt()))
                .andExpect(status().isForbidden());
        mockMvc.perform(supprimer().with(jwt()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }

    // --- Succes : le service recoit le "sub" du JWT ---

    @ParameterizedTest
    @EnumSource(value = RoleCollector.class, names = {"SELLER", "ADMIN"})
    void proprietaireVendeurOuAdminModifieAvec200(RoleCollector role) throws Exception {
        when(annonceService.modifierAnnonce(anyLong(), any(), anyString())).thenReturn(ANNONCE_MODIFIEE);

        mockMvc.perform(modifier(ANNONCE_VALIDE)
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(role.autorite())))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(12))
                .andExpect(jsonPath("$.statut").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.vendeurId").doesNotExist());

        verify(annonceService).modifierAnnonce(12L, REQUETE_VALIDE, VENDEUR);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCollector.class, names = {"SELLER", "ADMIN"})
    void proprietaireVendeurOuAdminSupprimeAvec204(RoleCollector role) throws Exception {
        mockMvc.perform(supprimer()
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(role.autorite())))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(annonceService).supprimerAnnonce(12L, VENDEUR);
    }

    // --- Pas de mass assignment ---

    @Test
    void statutVendeurEtIdentifiantDuCorpsIgnores() throws Exception {
        when(annonceService.modifierAnnonce(anyLong(), any(), anyString())).thenReturn(ANNONCE_MODIFIEE);
        String tentative = "{\"titre\":\"Game Boy DMG-01\",\"description\":\"Console de 1989\",\"prix\":150.00,"
                + "\"statut\":\"PUBLIEE\",\"vendeurId\":\"pirate\",\"id\":99}";

        mockMvc.perform(modifier(tentative)
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(RoleCollector.SELLER.autorite())))
                .andExpect(status().isOk());

        // Identifiant pris dans l'URL, vendeur dans le JWT, seuls les champs du contrat transmis.
        verify(annonceService).modifierAnnonce(eq(12L), eq(REQUETE_VALIDE), eq(VENDEUR));
    }

    // --- Annonce introuvable ou d'un autre vendeur : 404 indiscernable ---

    @Test
    void modificationIntrouvableRenvoie404() throws Exception {
        when(annonceService.modifierAnnonce(anyLong(), any(), anyString()))
                .thenThrow(new AnnonceIntrouvableException(12L));

        mockMvc.perform(modifier(ANNONCE_VALIDE)
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(RoleCollector.ADMIN.autorite())))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Annonce introuvable"));
    }

    @Test
    void suppressionIntrouvableRenvoie404() throws Exception {
        doThrow(new AnnonceIntrouvableException(12L)).when(annonceService).supprimerAnnonce(anyLong(), anyString());

        mockMvc.perform(supprimer()
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(RoleCollector.SELLER.autorite())))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Annonce introuvable"));
    }

    // --- Validation (memes regles que la creation) ---

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
        "titre vide        | {\"titre\":\"  \",\"description\":\"Console\",\"prix\":10}       | titre",
        "description absente | {\"titre\":\"Game Boy\",\"prix\":10}                        | description",
        "prix absent       | {\"titre\":\"Game Boy\",\"description\":\"Console\"}            | prix",
        "prix negatif      | {\"titre\":\"Game Boy\",\"description\":\"Console\",\"prix\":-5} | prix",
        "prix trois decimales | {\"titre\":\"Game Boy\",\"description\":\"Console\",\"prix\":1.999} | prix"
    })
    void champInvalideRefuseAvec400(String cas, String json, String champ) throws Exception {
        mockMvc.perform(modifier(json)
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(RoleCollector.SELLER.autorite())))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Requete invalide"))
                .andExpect(jsonPath("$.erreurs[*].champ", hasItem(champ)));

        verifyNoInteractions(annonceService);
    }

    @Test
    void titreTropLongRefuseAvec400() throws Exception {
        String json = "{\"titre\":\"" + "T".repeat(121) + "\",\"description\":\"Console\",\"prix\":10}";

        mockMvc.perform(modifier(json)
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(RoleCollector.SELLER.autorite())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erreurs[*].champ", hasItem("titre")));

        verifyNoInteractions(annonceService);
    }

    // --- Perimetre ---

    @Test
    void patchResteFerme() throws Exception {
        mockMvc.perform(patch("/api/annonces/12").contentType(MediaType.APPLICATION_JSON).content(ANNONCE_VALIDE)
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(RoleCollector.SELLER.autorite())))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }

    @Test
    void modificationEtSuppressionDeLaCollectionFermees() throws Exception {
        mockMvc.perform(put("/api/annonces").contentType(MediaType.APPLICATION_JSON).content(ANNONCE_VALIDE)
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(RoleCollector.ADMIN.autorite())))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/annonces")
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(RoleCollector.ADMIN.autorite())))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }

    @Test
    void identifiantNonNumeriqueFerme() throws Exception {
        mockMvc.perform(delete("/api/annonces/bonjour")
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(RoleCollector.SELLER.autorite())))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }
}
