package com.collector.annonces_service.controller;

import com.collector.annonces_service.PostgresDeTest;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import com.collector.annonces_service.security.RoleCollector;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Moderation de bout en bout : securite, transitions de statut, visibilite publique, Flyway
 * (V1 + V2) et PostgreSQL 17 isole (Testcontainers). Chaque test est annule a la fin
 * (transaction de test). Les decisions concurrentes sont testees dans
 * ModerationConcurrenteIntegrationTest, qui a besoin de vraies transactions separees.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresDeTest.class)
@Transactional
class AdminAnnonceIntegrationTest {

    private static final String ADMIN = "a0000000-0000-4000-8000-000000000001";
    private static final String VENDEUR = "6f1c2d3e-0000-4000-8000-00000000abcd";
    /** 18 chiffres : accepte par la route {id:[0-9]{1,18}}, absent de la base. */
    private static final long ID_INEXISTANT = 999_999_999_999_999_999L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AnnonceRepository annonceRepository;

    @PersistenceContext
    private EntityManager entityManager;

    // --- Liste ---

    @Test
    void listeVideQuandAucuneAnnonceEnAttente() throws Exception {
        enregistrer(Annonce.STATUT_PUBLIEE, VENDEUR);
        enregistrer(Annonce.STATUT_REFUSEE, VENDEUR);

        mockMvc.perform(get("/api/admin/annonces/en-attente").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test
    void listeDesSeulesAnnoncesEnAttenteTrieesParIdentifiant() throws Exception {
        long premiere = enregistrer(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        enregistrer(Annonce.STATUT_PUBLIEE, VENDEUR);
        long historique = enregistrer(Annonce.STATUT_EN_ATTENTE, null);
        enregistrer(Annonce.STATUT_REFUSEE, VENDEUR);

        mockMvc.perform(get("/api/admin/annonces/en-attente").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(premiere))
                .andExpect(jsonPath("$[1].id").value(historique))
                .andExpect(jsonPath("$[*].statut").value(everyItem(is("EN_ATTENTE"))))
                .andExpect(jsonPath("$[0].vendeurId").doesNotExist());
    }

    // --- Approbation et refus ---

    @Test
    void approbationRendLAnnonceVisibleDuPublic() throws Exception {
        long id = enregistrer(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        mockMvc.perform(get("/api/annonces/" + id)).andExpect(status().isNotFound());

        mockMvc.perform(post("/api/admin/annonces/" + id + "/approuver").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.statut").value("PUBLIEE"));

        assertThat(relire(id).getStatut()).isEqualTo(Annonce.STATUT_PUBLIEE);
        assertThat(relire(id).getVendeurId()).isEqualTo(VENDEUR);
        mockMvc.perform(get("/api/annonces/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statut").value("PUBLIEE"));
        mockMvc.perform(get("/api/annonces"))
                .andExpect(jsonPath("$[?(@.id == " + id + ")]").isNotEmpty());
    }

    @Test
    void refusLaisseLAnnonceInvisibleDuPublic() throws Exception {
        long id = enregistrer(Annonce.STATUT_EN_ATTENTE, VENDEUR);

        mockMvc.perform(post("/api/admin/annonces/" + id + "/refuser").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statut").value("REFUSEE"));

        assertThat(relire(id).getStatut()).isEqualTo(Annonce.STATUT_REFUSEE);
        mockMvc.perform(get("/api/annonces/" + id)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/annonces"))
                .andExpect(jsonPath("$[?(@.id == " + id + ")]").isEmpty());
    }

    @Test
    void annonceHistoriqueModereeSansDevenirLaProprieteDePersonne() throws Exception {
        long id = enregistrer(Annonce.STATUT_EN_ATTENTE, null);

        mockMvc.perform(post("/api/admin/annonces/" + id + "/approuver").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isOk());

        Annonce relue = relire(id);
        assertThat(relue.getStatut()).isEqualTo(Annonce.STATUT_PUBLIEE);
        assertThat(relue.getVendeurId()).isNull();
    }

    @Test
    void statutEnvoyeDansLeCorpsIgnore() throws Exception {
        long id = enregistrer(Annonce.STATUT_EN_ATTENTE, VENDEUR);

        mockMvc.perform(post("/api/admin/annonces/" + id + "/refuser")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"statut\":\"PUBLIEE\",\"vendeurId\":\"" + ADMIN + "\"}")
                        .with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statut").value("REFUSEE"));

        assertThat(relire(id).getVendeurId()).isEqualTo(VENDEUR);
    }

    // --- Transitions interdites : 409 sans changement ---

    @ParameterizedTest
    @ValueSource(strings = {Annonce.STATUT_PUBLIEE, Annonce.STATUT_REFUSEE})
    void annonceDejaModereeRenvoie409(String statut) throws Exception {
        long id = enregistrer(statut, VENDEUR);

        mockMvc.perform(post("/api/admin/annonces/" + id + "/approuver").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Transition de statut interdite"));
        mockMvc.perform(post("/api/admin/annonces/" + id + "/refuser").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isConflict());

        assertThat(relire(id).getStatut()).isEqualTo(statut);
    }

    @Test
    void secondeDecisionContradictoireRenvoie409() throws Exception {
        long id = enregistrer(Annonce.STATUT_EN_ATTENTE, VENDEUR);

        mockMvc.perform(post("/api/admin/annonces/" + id + "/approuver").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/annonces/" + id + "/refuser").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isConflict());

        assertThat(relire(id).getStatut()).isEqualTo(Annonce.STATUT_PUBLIEE);
    }

    @Test
    void annonceInexistanteRenvoie404() throws Exception {
        mockMvc.perform(post("/api/admin/annonces/" + ID_INEXISTANT + "/approuver").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/admin/annonces/" + ID_INEXISTANT + "/refuser").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isNotFound());
    }

    // --- Pas d'auto-moderation ---

    @Test
    void vendeurNePeutPasApprouverSaPropreAnnonce() throws Exception {
        long id = enregistrer(Annonce.STATUT_EN_ATTENTE, VENDEUR);

        mockMvc.perform(post("/api/admin/annonces/" + id + "/approuver").with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isForbidden());

        assertThat(relire(id).getStatut()).isEqualTo(Annonce.STATUT_EN_ATTENTE);
    }

    @Test
    void administrateurVendeurNePeutPasModererSaPropreAnnonce() throws Exception {
        // Un ADMIN peut creer des annonces : il ne doit pas pouvoir les publier lui-meme.
        long id = enregistrer(Annonce.STATUT_EN_ATTENTE, ADMIN);

        mockMvc.perform(post("/api/admin/annonces/" + id + "/approuver").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Moderation interdite"));
        mockMvc.perform(post("/api/admin/annonces/" + id + "/refuser").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isForbidden());

        assertThat(relire(id).getStatut()).isEqualTo(Annonce.STATUT_EN_ATTENTE);
    }

    // --- Roles : aucune modification en base ---

    @Test
    void anonymeAcheteurEtVendeurNeModerentPas() throws Exception {
        long id = enregistrer(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        String approuver = "/api/admin/annonces/" + id + "/approuver";

        mockMvc.perform(post(approuver)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(approuver).with(en(ADMIN, RoleCollector.BUYER))).andExpect(status().isForbidden());
        mockMvc.perform(post(approuver).with(en(ADMIN, RoleCollector.SELLER))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/annonces/en-attente")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/annonces/en-attente").with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isForbidden());

        assertThat(relire(id).getStatut()).isEqualTo(Annonce.STATUT_EN_ATTENTE);
    }

    // --- Outils ---

    private static RequestPostProcessor en(String sub, RoleCollector role) {
        return jwt().jwt(j -> j.subject(sub)).authorities(role.autorite());
    }

    private long enregistrer(String statut, String vendeurId) {
        Annonce annonce = new Annonce(null, "Game Boy DMG-01", "Console de 1989", new BigDecimal("140.00"), statut);
        annonce.setVendeurId(vendeurId);
        long id = annonceRepository.saveAndFlush(annonce).getId();
        entityManager.clear();
        return id;
    }

    private Annonce relire(long id) {
        entityManager.flush();
        entityManager.clear();
        return annonceRepository.findById(id).orElseThrow();
    }
}
