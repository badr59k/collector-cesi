package com.collector.annonces_service.controller;

import com.collector.annonces_service.PostgresDeTest;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import com.collector.annonces_service.security.RoleCollector;
import com.jayway.jsonpath.JsonPath;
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
import org.springframework.security.core.GrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Messagerie de bout en bout : securite, controle d'appartenance, Flyway (V1 a V4) et
 * PostgreSQL 17 isole (Testcontainers). Chaque test est annule a la fin (transaction de test) ;
 * les verifications en base passent par des requetes SQL, apres ecriture des changements.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresDeTest.class)
@Transactional
class MessagerieIntegrationTest {

    private static final String VENDEUR = "50000000-0000-4000-8000-00000000a001";
    private static final String ACHETEUR = "b0000000-0000-4000-8000-00000000b001";
    private static final String AUTRE_ACHETEUR = "b0000000-0000-4000-8000-00000000b002";
    private static final String TIERS = "c0000000-0000-4000-8000-00000000c001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AnnonceRepository annonceRepository;

    @PersistenceContext
    private EntityManager entityManager;

    private static RequestPostProcessor en(String sub, RoleCollector... roles) {
        GrantedAuthority[] autorites = Arrays.stream(roles).map(RoleCollector::autorite).toArray(GrantedAuthority[]::new);
        return jwt().jwt(j -> j.subject(sub)).authorities(autorites);
    }

    private long annonce(String statut, String vendeurId) {
        Annonce annonce = new Annonce(null, "Game Boy DMG-01", "Console de 1989", new BigDecimal("140.00"), statut);
        annonce.setVendeurId(vendeurId);
        return annonceRepository.saveAndFlush(annonce).getId();
    }

    private ResultActions ouvrir(long annonceId, RequestPostProcessor qui) throws Exception {
        return mockMvc.perform(post("/api/conversations").contentType(MediaType.APPLICATION_JSON)
                .content("{\"annonceId\":" + annonceId + "}").with(qui));
    }

    /** Ouvre une conversation par l'acheteur et renvoie son identifiant. */
    private long conversation(long annonceId, String acheteur) throws Exception {
        String json = ouvrir(annonceId, en(acheteur, RoleCollector.BUYER)).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private ResultActions envoyer(long conversationId, String contenu, RequestPostProcessor qui) throws Exception {
        String echappe = contenu.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r");
        String json = "{\"contenu\":\"" + echappe + "\"}";
        return mockMvc.perform(post("/api/conversations/" + conversationId + "/messages")
                .contentType(MediaType.APPLICATION_JSON).content(json).with(qui));
    }

    private long compter(String sql) {
        entityManager.flush();
        return ((Number) entityManager.createNativeQuery(sql).getSingleResult()).longValue();
    }

    private void changerStatut(long annonceId, String statut) {
        entityManager.flush();
        entityManager.createNativeQuery("UPDATE annonce SET statut = :statut WHERE id = :id")
                .setParameter("statut", statut).setParameter("id", annonceId).executeUpdate();
        entityManager.clear();
    }

    // --- Ouverture ---

    @Test
    void acheteurOuvreUneConversationSurUneAnnoncePubliee() throws Exception {
        long annonce = annonce(Annonce.STATUT_PUBLIEE, VENDEUR);

        String json = ouvrir(annonce, en(ACHETEUR, RoleCollector.BUYER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.annonce.id").value(annonce))
                .andExpect(jsonPath("$.annonce.titre").value("Game Boy DMG-01"))
                .andExpect(jsonPath("$.annonce.enLigne").value(true))
                .andExpect(jsonPath("$.monRole").value("ACHETEUR"))
                .andExpect(jsonPath("$.ecritureOuverte").value(true))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(json, "$.id")).longValue();

        // Participants imposes par le serveur : sub du jeton et vendeur de l'annonce en base.
        assertThat(compter("SELECT count(*) FROM conversation WHERE id = " + id + " AND annonce_id = " + annonce
                + " AND acheteur_id = '" + ACHETEUR + "' AND vendeur_id = '" + VENDEUR + "'")).isEqualTo(1);
    }

    @Test
    void memeAcheteurEtMemeAnnonceRetrouventLaMemeConversation() throws Exception {
        long annonce = annonce(Annonce.STATUT_PUBLIEE, VENDEUR);
        long premiere = conversation(annonce, ACHETEUR);

        ouvrir(annonce, en(ACHETEUR, RoleCollector.BUYER))
                .andExpect(status().isOk())
                .andExpect(header().string("Location", "/api/conversations/" + premiere))
                .andExpect(jsonPath("$.id").value(premiere));

        assertThat(compter("SELECT count(*) FROM conversation WHERE annonce_id = " + annonce)).isEqualTo(1);
    }

    @Test
    void unAutreAcheteurObtientUneConversationDistincte() throws Exception {
        long annonce = annonce(Annonce.STATUT_PUBLIEE, VENDEUR);

        long premiere = conversation(annonce, ACHETEUR);
        long seconde = conversation(annonce, AUTRE_ACHETEUR);

        assertThat(seconde).isNotEqualTo(premiere);
        assertThat(compter("SELECT count(*) FROM conversation WHERE annonce_id = " + annonce)).isEqualTo(2);
    }

    @Test
    void leVendeurNePeutNiUsurperUnAcheteurNiSeContacter() throws Exception {
        long annonce = annonce(Annonce.STATUT_PUBLIEE, VENDEUR);

        // Sans role BUYER : refuse par la securite.
        ouvrir(annonce, en(VENDEUR, RoleCollector.SELLER)).andExpect(status().isForbidden());
        // Avec les roles BUYER et SELLER : refuse sur sa propre annonce.
        ouvrir(annonce, en(VENDEUR, RoleCollector.BUYER, RoleCollector.SELLER))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Contact interdit"));

        assertThat(compter("SELECT count(*) FROM conversation WHERE annonce_id = " + annonce)).isZero();
    }

    @Test
    void leVendeurRepondDansUneConversationExistante() throws Exception {
        long id = conversation(annonce(Annonce.STATUT_PUBLIEE, VENDEUR), ACHETEUR);

        envoyer(id, "Oui, toujours disponible.", en(VENDEUR, RoleCollector.SELLER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.auteur").value("VENDEUR"))
                .andExpect(jsonPath("$.deMoi").value(true));
        mockMvc.perform(get("/api/conversations/" + id).with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.monRole").value("VENDEUR"));
    }

    @ParameterizedTest
    @ValueSource(strings = {Annonce.STATUT_EN_ATTENTE, Annonce.STATUT_REFUSEE})
    void annonceNonPublieeRefuseeSansReveler(String statut) throws Exception {
        long annonce = annonce(statut, VENDEUR);

        ouvrir(annonce, en(ACHETEUR, RoleCollector.BUYER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Annonce introuvable"));
        ouvrir(999_999_999_999_999_999L, en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isNotFound());

        assertThat(compter("SELECT count(*) FROM conversation WHERE annonce_id = " + annonce)).isZero();
    }

    @Test
    void annonceSansVendeurRefusee() throws Exception {
        long annonce = annonce(Annonce.STATUT_PUBLIEE, null);

        ouvrir(annonce, en(ACHETEUR, RoleCollector.BUYER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Conversation impossible"));
    }

    // --- Acces des tiers ---

    @Test
    void unTiersNePeutNiListerNiLireNiEcrire() throws Exception {
        long id = conversation(annonce(Annonce.STATUT_PUBLIEE, VENDEUR), ACHETEUR);
        envoyer(id, "Bonjour", en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isCreated());

        for (RequestPostProcessor tiers : new RequestPostProcessor[] {
            en(TIERS, RoleCollector.BUYER), en(TIERS, RoleCollector.SELLER), en(TIERS, RoleCollector.ADMIN)}) {
            mockMvc.perform(get("/api/conversations").with(tiers))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(0));
            mockMvc.perform(get("/api/conversations/" + id).with(tiers))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.title").value("Conversation introuvable"));
            mockMvc.perform(get("/api/conversations/" + id + "/messages").with(tiers))
                    .andExpect(status().isNotFound());
            envoyer(id, "Intrusion", tiers).andExpect(status().isNotFound());
        }
        // Meme reponse que pour une conversation inexistante.
        mockMvc.perform(get("/api/conversations/999999999999999999").with(en(TIERS, RoleCollector.BUYER)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Conversation introuvable"));

        assertThat(compter("SELECT count(*) FROM message WHERE conversation_id = " + id)).isEqualTo(1);
    }

    // --- Messages ---

    @Test
    void messagesPersistesDansLOrdreChronologiqueEtPagines() throws Exception {
        long id = conversation(annonce(Annonce.STATUT_PUBLIEE, VENDEUR), ACHETEUR);
        envoyer(id, "Bonjour, toujours dispo ?", en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isCreated());
        envoyer(id, "Oui !", en(VENDEUR, RoleCollector.SELLER)).andExpect(status().isCreated());
        envoyer(id, "  <b>Super</b>\r\nmerci  ", en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isCreated());

        assertThat(compter("SELECT count(*) FROM message WHERE conversation_id = " + id)).isEqualTo(3);
        // Texte brut normalise, stocke tel quel (aucun HTML interprete ni echappe en base).
        assertThat(compter("SELECT count(*) FROM message WHERE contenu = '<b>Super</b>' || chr(10) || 'merci'"))
                .isEqualTo(1);

        mockMvc.perform(get("/api/conversations/" + id + "/messages").with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elements[*].contenu").value(contains("Bonjour, toujours dispo ?", "Oui !", "<b>Super</b>\nmerci")))
                .andExpect(jsonPath("$.elements[*].auteur").value(contains("ACHETEUR", "VENDEUR", "ACHETEUR")))
                .andExpect(jsonPath("$.elements[*].deMoi").value(contains(false, true, false)))
                .andExpect(jsonPath("$.totalElements").value(3));

        mockMvc.perform(get("/api/conversations/" + id + "/messages?page=1&taille=2").with(en(ACHETEUR, RoleCollector.BUYER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elements[*].contenu").value(contains("<b>Super</b>\nmerci")))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.taille").value(2))
                .andExpect(jsonPath("$.totalPages").value(2));
        mockMvc.perform(get("/api/conversations/" + id + "/messages?taille=51").with(en(ACHETEUR, RoleCollector.BUYER)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void laConversationLaPlusRecemmentActiveArriveEnTete() throws Exception {
        long ancienne = conversation(annonce(Annonce.STATUT_PUBLIEE, VENDEUR), ACHETEUR);
        long recente = conversation(annonce(Annonce.STATUT_PUBLIEE, VENDEUR), ACHETEUR);
        mockMvc.perform(get("/api/conversations").with(en(ACHETEUR, RoleCollector.BUYER)))
                .andExpect(jsonPath("$.elements[*].id").value(contains((int) recente, (int) ancienne)));

        envoyer(ancienne, "Je reviens vers vous", en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isCreated());

        mockMvc.perform(get("/api/conversations").with(en(ACHETEUR, RoleCollector.BUYER)))
                .andExpect(jsonPath("$.elements[*].id").value(contains((int) ancienne, (int) recente)));
        // Le vendeur voit les memes conversations, dans le meme ordre.
        mockMvc.perform(get("/api/conversations?taille=1").with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(jsonPath("$.elements[*].id").value(contains((int) ancienne)))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void messagesInvalidesRefusesSansRienEnregistrer() throws Exception {
        long id = conversation(annonce(Annonce.STATUT_PUBLIEE, VENDEUR), ACHETEUR);
        RequestPostProcessor acheteur = en(ACHETEUR, RoleCollector.BUYER);

        envoyer(id, "   ", acheteur).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Le message ne peut pas etre vide."));
        envoyer(id, "x".repeat(2001), acheteur).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Le message ne doit pas depasser 2000 caracteres."));
        envoyer(id, "Ecris-moi : jean.dupont@mail.fr", acheteur).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Message invalide"));
        envoyer(id, "Appelle le 06 12 34 56 78", acheteur).andExpect(status().isBadRequest());
        envoyer(id, "Paiement par PayPal ?", acheteur).andExpect(status().isBadRequest());

        assertThat(compter("SELECT count(*) FROM message WHERE conversation_id = " + id)).isZero();
        envoyer(id, "x".repeat(2000), acheteur).andExpect(status().isCreated());
    }

    // --- Depublication et suppression de l'annonce ---

    @Test
    void annonceRepasseeEnAttenteMasqueeALAcheteurMaisConversationOuverte() throws Exception {
        long annonce = annonce(Annonce.STATUT_PUBLIEE, VENDEUR);
        long id = conversation(annonce, ACHETEUR);
        // Le vendeur modifie son annonce : elle repasse EN_ATTENTE.
        mockMvc.perform(put("/api/annonces/" + annonce).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"titre\":\"Titre non modere\",\"description\":\"Nouvelle description\",\"prix\":99}")
                        .with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(get("/api/conversations/" + id).with(en(ACHETEUR, RoleCollector.BUYER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.annonce.id").value(annonce))
                .andExpect(jsonPath("$.annonce.enLigne").value(false))
                .andExpect(jsonPath("$.annonce.titre").doesNotExist())
                .andExpect(jsonPath("$.annonce.prix").doesNotExist())
                .andExpect(jsonPath("$.ecritureOuverte").value(true));
        mockMvc.perform(get("/api/conversations").with(en(ACHETEUR, RoleCollector.BUYER)))
                .andExpect(jsonPath("$.elements[0].annonce.titre").doesNotExist());
        // Le vendeur voit toujours sa propre annonce.
        mockMvc.perform(get("/api/conversations/" + id).with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(jsonPath("$.annonce.titre").value("Titre non modere"));
        // Les echanges continuent ; une nouvelle conversation reste impossible.
        envoyer(id, "Le prix a change ?", en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isCreated());
        ouvrir(annonce, en(AUTRE_ACHETEUR, RoleCollector.BUYER)).andExpect(status().isNotFound());
    }

    @Test
    void annonceRefuseeConversationLisibleEnLectureSeule() throws Exception {
        long annonce = annonce(Annonce.STATUT_PUBLIEE, VENDEUR);
        long id = conversation(annonce, ACHETEUR);
        envoyer(id, "Bonjour", en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isCreated());
        changerStatut(annonce, Annonce.STATUT_REFUSEE);

        mockMvc.perform(get("/api/conversations/" + id).with(en(ACHETEUR, RoleCollector.BUYER)))
                .andExpect(jsonPath("$.ecritureOuverte").value(false))
                .andExpect(jsonPath("$.annonce.titre").doesNotExist());
        mockMvc.perform(get("/api/conversations/" + id + "/messages").with(en(ACHETEUR, RoleCollector.BUYER)))
                .andExpect(jsonPath("$.totalElements").value(1));
        envoyer(id, "Encore la ?", en(ACHETEUR, RoleCollector.BUYER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Conversation fermee"));
        envoyer(id, "Desole", en(VENDEUR, RoleCollector.SELLER)).andExpect(status().isConflict());

        assertThat(compter("SELECT count(*) FROM message WHERE conversation_id = " + id)).isEqualTo(1);
    }

    @Test
    void suppressionDeLAnnonceSupprimeSesConversationsEtMessages() throws Exception {
        long annonce = annonce(Annonce.STATUT_PUBLIEE, VENDEUR);
        long conservee = annonce(Annonce.STATUT_PUBLIEE, VENDEUR);
        long id = conversation(annonce, ACHETEUR);
        long autre = conversation(conservee, ACHETEUR);
        envoyer(id, "Bonjour", en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isCreated());
        envoyer(autre, "Et celle-ci ?", en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isCreated());
        // Etat ecrit en base, contexte de persistance vide : comme une nouvelle requete en production.
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(delete("/api/annonces/" + annonce).with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isNoContent());
        entityManager.flush();
        entityManager.clear();

        assertThat(compter("SELECT count(*) FROM conversation WHERE id = " + id)).isZero();
        assertThat(compter("SELECT count(*) FROM message WHERE conversation_id = " + id)).isZero();
        mockMvc.perform(get("/api/conversations/" + id).with(en(ACHETEUR, RoleCollector.BUYER)))
                .andExpect(status().isNotFound());
        // Les conversations des autres annonces sont conservees.
        assertThat(compter("SELECT count(*) FROM message WHERE conversation_id = " + autre)).isEqualTo(1);
    }
}
