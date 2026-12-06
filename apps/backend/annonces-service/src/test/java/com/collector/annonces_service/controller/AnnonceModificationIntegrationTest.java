package com.collector.annonces_service.controller;

import com.collector.annonces_service.PostgresDeTest;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import com.collector.annonces_service.security.RoleCollector;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Modification et suppression de bout en bout : securite, controle de propriete, Flyway (V1 + V2)
 * et PostgreSQL 17 isole (Testcontainers). Chaque test est annule a la fin (transaction de test) ;
 * le contexte de persistance est vide avant chaque relecture pour lire ce qui est reellement en base.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresDeTest.class)
@Transactional
class AnnonceModificationIntegrationTest {

    private static final String PROPRIETAIRE = "6f1c2d3e-0000-4000-8000-00000000abcd";
    private static final String AUTRE_VENDEUR = "0a0b0c0d-0000-4000-8000-00000000ffff";
    /**
     * Identifiant valide pour la route (18 chiffres au plus, comme {id:[0-9]{1,18}}) mais absent
     * de la base. Long.MAX_VALUE (19 chiffres) ne correspondrait a aucune route : refus 403 par
     * denyAll avant le controleur, sans jamais tester le 404 du service.
     */
    private static final long ID_INEXISTANT = 999_999_999_999_999_999L;
    private static final String NOUVELLE_SAISIE =
            "{\"titre\":\"Game Boy DMG-01 boite\",\"description\":\"Console de 1989, complete\",\"prix\":175.50}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AnnonceRepository annonceRepository;

    @PersistenceContext
    private EntityManager entityManager;

    // --- Modification ---

    @ParameterizedTest
    @EnumSource(value = RoleCollector.class, names = {"SELLER", "ADMIN"})
    void proprietaireModifieUneAnnoncePublieeQuiRepasseEnAttente(RoleCollector role) throws Exception {
        long id = enregistrer(Annonce.STATUT_PUBLIEE, PROPRIETAIRE);
        // Le client tente d'imposer statut, vendeur et identifiant : tout est ignore.
        String json = "{\"titre\":\"Game Boy DMG-01 boite\",\"description\":\"Console de 1989, complete\","
                + "\"prix\":175.50,\"statut\":\"PUBLIEE\",\"vendeurId\":\"" + AUTRE_VENDEUR + "\",\"id\":1}";

        mockMvc.perform(put("/api/annonces/" + id).contentType(MediaType.APPLICATION_JSON).content(json)
                        .with(en(PROPRIETAIRE, role)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.titre").value("Game Boy DMG-01 boite"))
                .andExpect(jsonPath("$.statut").value("EN_ATTENTE"));

        Annonce relue = relire(id);
        assertThat(relue.getTitre()).isEqualTo("Game Boy DMG-01 boite");
        assertThat(relue.getDescription()).isEqualTo("Console de 1989, complete");
        assertThat(relue.getPrix()).isEqualByComparingTo(new BigDecimal("175.50"));
        assertThat(relue.getStatut()).isEqualTo(Annonce.STATUT_EN_ATTENTE);
        assertThat(relue.getVendeurId()).isEqualTo(PROPRIETAIRE);

        // Retiree du catalogue public jusqu'a une nouvelle moderation.
        mockMvc.perform(get("/api/annonces/" + id))
                .andExpect(status().isNotFound());
    }

    @Test
    void autreVendeurNeModifiePasEtObtient404() throws Exception {
        long id = enregistrer(Annonce.STATUT_PUBLIEE, PROPRIETAIRE);

        mockMvc.perform(modifier(id).with(en(AUTRE_VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Annonce introuvable"));

        assertInchangee(id, PROPRIETAIRE);
    }

    @Test
    void adminNeModifiePasLAnnonceDUnAutre() throws Exception {
        long id = enregistrer(Annonce.STATUT_PUBLIEE, PROPRIETAIRE);

        mockMvc.perform(modifier(id).with(en(AUTRE_VENDEUR, RoleCollector.ADMIN)))
                .andExpect(status().isNotFound());

        assertInchangee(id, PROPRIETAIRE);
    }

    @Test
    void annonceHistoriqueSansProprietaireNonModifiableMemeParAdmin() throws Exception {
        long id = enregistrer(Annonce.STATUT_PUBLIEE, null);

        mockMvc.perform(modifier(id).with(en(PROPRIETAIRE, RoleCollector.ADMIN)))
                .andExpect(status().isNotFound());

        assertInchangee(id, null);
    }

    @Test
    void modificationDAnnonceInexistanteRenvoie404() throws Exception {
        mockMvc.perform(modifier(ID_INEXISTANT).with(en(PROPRIETAIRE, RoleCollector.SELLER)))
                .andExpect(status().isNotFound());
    }

    @Test
    void modificationInvalideNeChangeRien() throws Exception {
        long id = enregistrer(Annonce.STATUT_PUBLIEE, PROPRIETAIRE);

        mockMvc.perform(put("/api/annonces/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"titre\":\"\",\"description\":\"Console\",\"prix\":-1}")
                        .with(en(PROPRIETAIRE, RoleCollector.SELLER)))
                .andExpect(status().isBadRequest());

        assertInchangee(id, PROPRIETAIRE);
    }

    @Test
    void acheteurNeModifiePas() throws Exception {
        long id = enregistrer(Annonce.STATUT_PUBLIEE, PROPRIETAIRE);

        // Meme si le "sub" correspond, le role BUYER est refuse avant tout acces a la base.
        mockMvc.perform(modifier(id).with(en(PROPRIETAIRE, RoleCollector.BUYER)))
                .andExpect(status().isForbidden());

        assertInchangee(id, PROPRIETAIRE);
    }

    // --- Suppression ---

    @ParameterizedTest
    @EnumSource(value = RoleCollector.class, names = {"SELLER", "ADMIN"})
    void proprietaireSupprimeReellement(RoleCollector role) throws Exception {
        long id = enregistrer(Annonce.STATUT_PUBLIEE, PROPRIETAIRE);

        mockMvc.perform(delete("/api/annonces/" + id).with(en(PROPRIETAIRE, role)))
                .andExpect(status().isNoContent());

        entityManager.flush();
        entityManager.clear();
        assertThat(annonceRepository.findById(id)).isEmpty();
        mockMvc.perform(get("/api/annonces/" + id))
                .andExpect(status().isNotFound());
    }

    @Test
    void autreVendeurOuAdminNeSupprimePas() throws Exception {
        long id = enregistrer(Annonce.STATUT_PUBLIEE, PROPRIETAIRE);

        mockMvc.perform(delete("/api/annonces/" + id).with(en(AUTRE_VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/annonces/" + id).with(en(AUTRE_VENDEUR, RoleCollector.ADMIN)))
                .andExpect(status().isNotFound());

        assertInchangee(id, PROPRIETAIRE);
    }

    @Test
    void annonceHistoriqueSansProprietaireNonSupprimableMemeParAdmin() throws Exception {
        long id = enregistrer(Annonce.STATUT_PUBLIEE, null);

        mockMvc.perform(delete("/api/annonces/" + id).with(en(PROPRIETAIRE, RoleCollector.ADMIN)))
                .andExpect(status().isNotFound());

        assertInchangee(id, null);
    }

    @Test
    void suppressionDAnnonceInexistanteRenvoie404() throws Exception {
        mockMvc.perform(delete("/api/annonces/" + ID_INEXISTANT).with(en(PROPRIETAIRE, RoleCollector.SELLER)))
                .andExpect(status().isNotFound());
    }

    @Test
    void anonymeEtAcheteurNeSupprimentPas() throws Exception {
        long id = enregistrer(Annonce.STATUT_PUBLIEE, PROPRIETAIRE);

        mockMvc.perform(delete("/api/annonces/" + id))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/annonces/" + id).with(en(PROPRIETAIRE, RoleCollector.BUYER)))
                .andExpect(status().isForbidden());

        assertInchangee(id, PROPRIETAIRE);
    }

    // --- Non-regression GET et POST ---

    @Test
    void consultationEtCreationInchangees() throws Exception {
        long publiee = enregistrer(Annonce.STATUT_PUBLIEE, PROPRIETAIRE);

        mockMvc.perform(get("/api/annonces"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + publiee + ")]").isNotEmpty());
        mockMvc.perform(get("/api/annonces/" + publiee))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statut").value("PUBLIEE"));
        mockMvc.perform(post("/api/annonces").contentType(MediaType.APPLICATION_JSON).content(NOUVELLE_SAISIE)
                        .with(en(PROPRIETAIRE, RoleCollector.SELLER)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.statut").value("EN_ATTENTE"));
    }

    // --- Outils ---

    private static MockHttpServletRequestBuilder modifier(long id) {
        return put("/api/annonces/" + id).contentType(MediaType.APPLICATION_JSON).content(NOUVELLE_SAISIE);
    }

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

    private void assertInchangee(long id, String vendeurId) {
        Annonce relue = relire(id);
        assertThat(relue.getTitre()).isEqualTo("Game Boy DMG-01");
        assertThat(relue.getDescription()).isEqualTo("Console de 1989");
        assertThat(relue.getPrix()).isEqualByComparingTo(new BigDecimal("140.00"));
        assertThat(relue.getStatut()).isEqualTo(Annonce.STATUT_PUBLIEE);
        assertThat(relue.getVendeurId()).isEqualTo(vendeurId);
    }
}
