package com.collector.annonces_service.controller;

import com.collector.annonces_service.PostgresDeTest;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Route interne sur PostgreSQL 17 (Testcontainers) : statut reel de chaque annonce, sans la rendre
 * visible sur l'API publique. Transaction de test annulee a la fin de chaque test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresDeTest.class)
@TestPropertySource(properties = "collector.interne.messagerie.client-id=collector-messagerie")
@Transactional
class AnnonceInterneIntegrationTest {

    private static final String VENDEUR = "8f3b2c1e-4d5a-4b6c-9e7f-0a1b2c3d4e5f";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AnnonceRepository annonceRepository;

    private long annonce(String statut, String vendeurId) {
        Annonce annonce = new Annonce(null, "Titre prive", "Description privee", new BigDecimal("140.00"), statut);
        annonce.setVendeurId(vendeurId);
        return annonceRepository.saveAndFlush(annonce).getId();
    }

    @ParameterizedTest
    @ValueSource(strings = {Annonce.STATUT_EN_ATTENTE, Annonce.STATUT_REFUSEE, Annonce.STATUT_PUBLIEE})
    void statutReelSansRendreLAnnonceVisible(String statut) throws Exception {
        long id = annonce(statut, VENDEUR);

        mockMvc.perform(get("/api/interne/annonces/" + id + "/contact").with(AnnonceInterneControllerTest.jetonTechnique()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.annonceId").value(id))
                .andExpect(jsonPath("$.statut").value(statut))
                .andExpect(jsonPath("$.vendeurId").value(VENDEUR))
                .andExpect(jsonPath("$.titre").doesNotExist())
                .andExpect(jsonPath("$.prix").doesNotExist())
                .andExpect(jsonPath("$.description").doesNotExist());

        // L'API publique reste inchangee : seule une annonce publiee y est visible.
        mockMvc.perform(get("/api/annonces/" + id))
                .andExpect(Annonce.STATUT_PUBLIEE.equals(statut) ? status().isOk() : status().isNotFound());
    }

    @Test
    void annonceHistoriqueSansVendeur() throws Exception {
        long id = annonce(Annonce.STATUT_PUBLIEE, null);

        mockMvc.perform(get("/api/interne/annonces/" + id + "/contact").with(AnnonceInterneControllerTest.jetonTechnique()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vendeurId").value(nullValue()));
    }

    @Test
    void annonceAbsente404() throws Exception {
        mockMvc.perform(get("/api/interne/annonces/999999999999999999/contact").with(AnnonceInterneControllerTest.jetonTechnique()))
                .andExpect(status().isNotFound());
    }
}
