package com.collector.annonces_service.controller;

import com.collector.annonces_service.PostgresDeTest;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import com.collector.annonces_service.security.RoleCollector;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Creation d'annonce de bout en bout : securite, service, Flyway (V1 + V2) et PostgreSQL 17
 * isole (Testcontainers). Chaque test est annule a la fin (transaction de test).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresDeTest.class)
@Transactional
class AnnonceCreationIntegrationTest {

    private static final String VENDEUR = "6f1c2d3e-0000-4000-8000-00000000abcd";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AnnonceRepository annonceRepository;

    @Test
    void annonceCreeeEnAttentePourLeVendeurDuJwtEtInvisibleDuPublic() throws Exception {
        // Le client tente d'imposer statut, vendeur et identifiant : tout est ignore.
        String json = "{\"titre\":\"Game Boy DMG-01\",\"description\":\"Console de 1989\",\"prix\":140.00,"
                + "\"statut\":\"PUBLIEE\",\"vendeurId\":\"pirate\",\"id\":1}";

        String reponse = mockMvc.perform(post("/api/annonces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json)
                        .with(jwt().jwt(j -> j.subject(VENDEUR)).authorities(RoleCollector.SELLER.autorite())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.statut").value("EN_ATTENTE"))
                .andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(reponse.replaceAll(".*\"id\":(\\d+).*", "$1"));

        // Persistance reelle en base.
        Annonce enregistree = annonceRepository.findById(id).orElseThrow();
        assertThat(enregistree.getStatut()).isEqualTo(Annonce.STATUT_EN_ATTENTE);
        assertThat(enregistree.getVendeurId()).isEqualTo(VENDEUR);
        assertThat(enregistree.getTitre()).isEqualTo("Game Boy DMG-01");
        assertThat(enregistree.getPrix()).isEqualByComparingTo(new BigDecimal("140.00"));

        // Invisible du public tant qu'elle n'est pas moderee.
        mockMvc.perform(get("/api/annonces"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + id + ")]").isEmpty());
        mockMvc.perform(get("/api/annonces/" + id))
                .andExpect(status().isNotFound());
    }

    @Test
    void acheteurNeCreeRienEnBase() throws Exception {
        long avant = annonceRepository.count();

        mockMvc.perform(post("/api/annonces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"titre\":\"Game Boy\",\"description\":\"Console\",\"prix\":10}")
                        .with(jwt().authorities(RoleCollector.BUYER.autorite())))
                .andExpect(status().isForbidden());

        assertThat(annonceRepository.count()).isEqualTo(avant);
    }
}
