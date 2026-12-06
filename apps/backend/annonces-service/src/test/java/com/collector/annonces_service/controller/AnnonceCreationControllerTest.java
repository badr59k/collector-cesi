package com.collector.annonces_service.controller;

import com.collector.annonces_service.config.SecurityConfig;
import com.collector.annonces_service.dto.AnnonceCreationRequest;
import com.collector.annonces_service.dto.AnnonceResponse;
import com.collector.annonces_service.security.RoleCollector;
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

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /api/annonces a travers la vraie chaine de securite : roles, identite du vendeur
 * et validation. Le service est simule ; la persistance est couverte par
 * AnnonceCreationIntegrationTest.
 */
@WebMvcTest(AnnonceController.class)
@Import(SecurityConfig.class)
class AnnonceCreationControllerTest {

    private static final String VENDEUR = "6f1c2d3e-0000-4000-8000-00000000abcd";
    private static final String ANNONCE_VALIDE =
            "{\"titre\":\"Game Boy DMG-01\",\"description\":\"Console de 1989\",\"prix\":140.00}";
    private static final AnnonceResponse ANNONCE_CREEE = new AnnonceResponse(
            12L, "Game Boy DMG-01", "Console de 1989", new BigDecimal("140.00"), "EN_ATTENTE");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AnnonceService annonceService;

    private static MockHttpServletRequestBuilder creer(String json) {
        return post("/api/annonces").contentType(MediaType.APPLICATION_JSON).content(json);
    }

    // --- Securite ---

    @Test
    void sansJetonRefuseAvec401() throws Exception {
        mockMvc.perform(creer(ANNONCE_VALIDE))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(annonceService);
    }

    @Test
    void acheteurRefuseAvec403() throws Exception {
        mockMvc.perform(creer(ANNONCE_VALIDE).with(jwt().authorities(RoleCollector.BUYER.autorite())))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }

    @Test
    void utilisateurSansRoleCollectorRefuseAvec403() throws Exception {
        mockMvc.perform(creer(ANNONCE_VALIDE).with(jwt()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCollector.class, names = {"SELLER", "ADMIN"})
    void vendeurOuAdminCreeAvec201(RoleCollector role) throws Exception {
        when(annonceService.creerAnnonce(any(), anyString())).thenReturn(ANNONCE_CREEE);

        mockMvc.perform(creer(ANNONCE_VALIDE)
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(role.autorite())))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(12))
                .andExpect(jsonPath("$.statut").value("EN_ATTENTE"))
                // L'identifiant Keycloak du vendeur n'est pas expose dans la reponse.
                .andExpect(jsonPath("$.vendeurId").doesNotExist())
                // L'URL publique de l'annonce repondrait 404 tant qu'elle est en attente.
                .andExpect(header().doesNotExist("Location"));
    }

    // --- Identite du vendeur et statut ---

    @Test
    void vendeurIssuDuJwtEtNonDuCorps() throws Exception {
        when(annonceService.creerAnnonce(any(), anyString())).thenReturn(ANNONCE_CREEE);
        String tentative = "{\"titre\":\"Game Boy DMG-01\",\"description\":\"Console de 1989\",\"prix\":140.00,"
                + "\"statut\":\"PUBLIEE\",\"vendeurId\":\"pirate\",\"id\":1}";

        mockMvc.perform(creer(tentative)
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(RoleCollector.SELLER.autorite())))
                .andExpect(status().isCreated());

        // Le service recoit uniquement les champs du contrat et le "sub" du JWT.
        verify(annonceService).creerAnnonce(
                eq(new AnnonceCreationRequest("Game Boy DMG-01", "Console de 1989", new BigDecimal("140.00"))),
                eq(VENDEUR));
    }

    // --- Validation ---

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
        "titre absent              | {\"description\":\"Console\",\"prix\":10}                    | titre",
        "titre vide                | {\"titre\":\"   \",\"description\":\"Console\",\"prix\":10}  | titre",
        "description absente       | {\"titre\":\"Game Boy\",\"prix\":10}                         | description",
        "prix absent               | {\"titre\":\"Game Boy\",\"description\":\"Console\"}         | prix",
        "prix nul                  | {\"titre\":\"Game Boy\",\"description\":\"Console\",\"prix\":0}     | prix",
        "prix negatif              | {\"titre\":\"Game Boy\",\"description\":\"Console\",\"prix\":-5}    | prix",
        "prix trois decimales      | {\"titre\":\"Game Boy\",\"description\":\"Console\",\"prix\":1.999} | prix",
        "prix trop grand           | {\"titre\":\"Game Boy\",\"description\":\"Console\",\"prix\":100000000} | prix"
    })
    void champInvalideRefuseAvec400(String cas, String json, String champ) throws Exception {
        mockMvc.perform(creer(json).with(jwt().authorities(RoleCollector.SELLER.autorite())))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Requete invalide"))
                .andExpect(jsonPath("$.erreurs[*].champ", hasItem(champ)));

        verifyNoInteractions(annonceService);
    }

    @Test
    void textesTropLongsRefusesAvec400() throws Exception {
        String json = "{\"titre\":\"" + "T".repeat(121) + "\",\"description\":\"" + "D".repeat(256)
                + "\",\"prix\":10}";

        mockMvc.perform(creer(json).with(jwt().authorities(RoleCollector.SELLER.autorite())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erreurs[*].champ", hasItem("titre")))
                .andExpect(jsonPath("$.erreurs[*].champ", hasItem("description")))
                // La valeur rejetee n'est jamais renvoyee.
                .andExpect(content().string(not(containsString("TTTTTTTTTT"))));

        verifyNoInteractions(annonceService);
    }

    @Test
    void jsonIllisibleRefuseSansDetailInterne() throws Exception {
        mockMvc.perform(creer("{\"titre\":\"Game Boy\",\"prix\":\"pas-un-nombre\"")
                        .with(jwt().authorities(RoleCollector.SELLER.autorite())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Le corps de la requete n'est pas un JSON d'annonce valide."))
                .andExpect(content().string(not(containsString("jackson"))))
                .andExpect(content().string(not(containsString("Exception"))));

        verifyNoInteractions(annonceService);
    }

    // --- Perimetre ---

    @Test
    void creationLimiteeALaCollection() throws Exception {
        // POST sur une annonce precise n'est pas une route declaree : refus par defaut.
        mockMvc.perform(post("/api/annonces/1").contentType(MediaType.APPLICATION_JSON).content(ANNONCE_VALIDE)
                        .with(jwt().authorities(RoleCollector.SELLER.autorite())))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }
}
