package com.collector.annonces_service.controller;

import com.collector.annonces_service.config.SecurityConfig;
import com.collector.annonces_service.dto.AnnonceResponse;
import com.collector.annonces_service.service.AnnonceIntrouvableException;
import com.collector.annonces_service.service.AnnonceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AnnonceController.class)
// Applique les vraies regles de securite : la consultation doit rester publique sans jeton.
@Import(SecurityConfig.class)
class AnnonceControllerTest {

    private static final AnnonceResponse GAME_BOY =
            new AnnonceResponse(1L, "Game Boy DMG-01", "Console de 1989", new BigDecimal("140.00"), "PUBLIEE");
    private static final AnnonceResponse VINYLE =
            new AnnonceResponse(2L, "Vinyle Homework", "Pressage 1997", new BigDecimal("180.00"), "PUBLIEE");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AnnonceService annonceService;

    @Test
    void listeVideRenvoieUnTableauJsonVide() throws Exception {
        when(annonceService.listerAnnonces()).thenReturn(List.of());

        mockMvc.perform(get("/api/annonces"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("[]"));
    }

    @Test
    void listeRenseigneeRenvoieLesAnnonces() throws Exception {
        when(annonceService.listerAnnonces()).thenReturn(List.of(GAME_BOY, VINYLE));

        mockMvc.perform(get("/api/annonces"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].titre").value("Game Boy DMG-01"))
                .andExpect(jsonPath("$[1].id").value(2))
                .andExpect(jsonPath("$[1].prix").value(180.00));
    }

    @Test
    void detailExistantRenvoieLAnnonce() throws Exception {
        when(annonceService.trouverAnnonce(1L)).thenReturn(GAME_BOY);

        mockMvc.perform(get("/api/annonces/1"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.titre").value("Game Boy DMG-01"))
                .andExpect(jsonPath("$.description").value("Console de 1989"))
                .andExpect(jsonPath("$.prix").value(140.00))
                .andExpect(jsonPath("$.statut").value("PUBLIEE"));
    }

    @Test
    void detailAbsentRenvoie404SansInformationInterne() throws Exception {
        when(annonceService.trouverAnnonce(999L)).thenThrow(new AnnonceIntrouvableException(999L));

        mockMvc.perform(get("/api/annonces/999"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Annonce introuvable"))
                .andExpect(jsonPath("$.detail").value("Aucune annonce ne correspond a cet identifiant."))
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(jsonPath("$.exception").doesNotExist())
                .andExpect(content().string(not(containsString("AnnonceIntrouvableException"))));
    }

    @Test
    void annonceNonPublieeEtAnnonceAbsenteDonnentLaMemeReponse() throws Exception {
        // Le service traite une annonce en attente ou refusee comme absente :
        // le client ne peut pas deviner son existence a partir de la reponse.
        when(annonceService.trouverAnnonce(7L)).thenThrow(new AnnonceIntrouvableException(7L));
        when(annonceService.trouverAnnonce(8L)).thenThrow(new AnnonceIntrouvableException(8L));

        String nonPubliee = mockMvc.perform(get("/api/annonces/7"))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        String absente = mockMvc.perform(get("/api/annonces/8"))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        assertThat(nonPubliee.replace("/7", "/{id}")).isEqualTo(absente.replace("/8", "/{id}"));
    }

    @Test
    void bonjourNEstPasInterpreteCommeUnIdentifiant() throws Exception {
        mockMvc.perform(get("/api/annonces/bonjour"))
                .andExpect(status().isOk())
                .andExpect(content().string("Bienvenue sur Collector, la marketplace des passionnés !!"));

        verifyNoInteractions(annonceService);
    }
}
