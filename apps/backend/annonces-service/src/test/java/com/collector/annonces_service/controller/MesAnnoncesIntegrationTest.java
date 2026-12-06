package com.collector.annonces_service.controller;

import com.collector.annonces_service.PostgresDeTest;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import com.collector.annonces_service.security.RoleCollector;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/annonces/mes-annonces de bout en bout : securite, filtre par proprietaire et tri
 * executes par PostgreSQL 17 (Testcontainers, Flyway V1 + V2). Chaque test est annule a la fin
 * (transaction de test).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresDeTest.class)
@Transactional
class MesAnnoncesIntegrationTest {

    private static final String MES_ANNONCES = "/api/annonces/mes-annonces";
    private static final String VENDEUR = "6f1c2d3e-0000-4000-8000-00000000abcd";
    private static final String AUTRE_VENDEUR = "0a0b0c0d-0000-4000-8000-00000000ffff";
    private static final String ADMIN = "a0000000-0000-4000-8000-000000000001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AnnonceRepository annonceRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void vendeurRecoitToutesSesAnnoncesDuPlusRecentAuPlusAncien() throws Exception {
        int enAttente = enregistrer("En attente", Annonce.STATUT_EN_ATTENTE, VENDEUR);
        enregistrer("Annonce d'un autre vendeur", Annonce.STATUT_PUBLIEE, AUTRE_VENDEUR);
        int publiee = enregistrer("Publiee", Annonce.STATUT_PUBLIEE, VENDEUR);
        enregistrer("Annonce historique", Annonce.STATUT_PUBLIEE, null);
        int refusee = enregistrer("Refusee", Annonce.STATUT_REFUSEE, VENDEUR);

        mockMvc.perform(get(MES_ANNONCES).with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[*].id", contains(refusee, publiee, enAttente)))
                .andExpect(jsonPath("$[*].statut", contains("REFUSEE", "PUBLIEE", "EN_ATTENTE")))
                .andExpect(jsonPath("$[0].vendeurId").doesNotExist());
    }

    @Test
    void adminRecoitUniquementSesPropresAnnonces() throws Exception {
        int aLui = enregistrer("Annonce de l'administrateur", Annonce.STATUT_EN_ATTENTE, ADMIN);
        enregistrer("Annonce d'un vendeur", Annonce.STATUT_PUBLIEE, VENDEUR);
        enregistrer("Annonce historique", Annonce.STATUT_EN_ATTENTE, null);

        mockMvc.perform(get(MES_ANNONCES).with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", contains(aLui)));
    }

    @Test
    void chaqueSubNeVoitQueSesAnnonces() throws Exception {
        int deA = enregistrer("Annonce de A", Annonce.STATUT_PUBLIEE, VENDEUR);
        int deB1 = enregistrer("Annonce de B", Annonce.STATUT_EN_ATTENTE, AUTRE_VENDEUR);
        int deB2 = enregistrer("Autre annonce de B", Annonce.STATUT_REFUSEE, AUTRE_VENDEUR);

        mockMvc.perform(get(MES_ANNONCES).with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(jsonPath("$[*].id", contains(deA)));
        mockMvc.perform(get(MES_ANNONCES).with(en(AUTRE_VENDEUR, RoleCollector.SELLER)))
                .andExpect(jsonPath("$[*].id", containsInAnyOrder(deB1, deB2)));
    }

    @Test
    void vendeurSansAnnonceRecoitTableauVide() throws Exception {
        enregistrer("Annonce d'un autre vendeur", Annonce.STATUT_PUBLIEE, AUTRE_VENDEUR);
        enregistrer("Annonce historique", Annonce.STATUT_PUBLIEE, null);

        mockMvc.perform(get(MES_ANNONCES).with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test
    void vendeurIdEnParametreNePermetPasDUsurpation() throws Exception {
        int aMoi = enregistrer("Mon annonce", Annonce.STATUT_EN_ATTENTE, VENDEUR);
        enregistrer("Annonce d'un autre vendeur", Annonce.STATUT_EN_ATTENTE, AUTRE_VENDEUR);

        mockMvc.perform(get(MES_ANNONCES)
                        .queryParam("vendeurId", AUTRE_VENDEUR)
                        .queryParam("vendeur_id", AUTRE_VENDEUR)
                        .queryParam("sub", AUTRE_VENDEUR)
                        .with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", contains(aMoi)));
    }

    @Test
    void anonymeEtAcheteurRefuses() throws Exception {
        enregistrer("Mon annonce", Annonce.STATUT_EN_ATTENTE, VENDEUR);

        mockMvc.perform(get(MES_ANNONCES))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(MES_ANNONCES).with(en(VENDEUR, RoleCollector.BUYER)))
                .andExpect(status().isForbidden());
    }

    @Test
    void catalogueEtDetailPublicsInchanges() throws Exception {
        int publiee = enregistrer("Publiee", Annonce.STATUT_PUBLIEE, VENDEUR);
        int enAttente = enregistrer("En attente", Annonce.STATUT_EN_ATTENTE, VENDEUR);
        int refusee = enregistrer("Refusee", Annonce.STATUT_REFUSEE, VENDEUR);

        // Le catalogue public ne montre toujours que les annonces publiees, sans jeton.
        mockMvc.perform(get("/api/annonces"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + publiee + ")]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.id == " + enAttente + ")]").isEmpty())
                .andExpect(jsonPath("$[?(@.id == " + refusee + ")]").isEmpty());
        mockMvc.perform(get("/api/annonces/" + publiee))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statut").value("PUBLIEE"));
        mockMvc.perform(get("/api/annonces/" + enAttente))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/annonces/bonjour"))
                .andExpect(status().isOk());
    }

    // --- Outils ---

    private static RequestPostProcessor en(String sub, RoleCollector role) {
        return jwt().jwt(j -> j.subject(sub)).authorities(role.autorite());
    }

    /** Enregistre une annonce et renvoie son identifiant (entier, comme lu par JsonPath). */
    private int enregistrer(String titre, String statut, String vendeurId) {
        Annonce annonce = new Annonce(null, titre, "Description", new BigDecimal("150.00"), statut);
        annonce.setVendeurId(vendeurId);
        long id = annonceRepository.saveAndFlush(annonce).getId();
        entityManager.clear();
        return Math.toIntExact(id);
    }
}
