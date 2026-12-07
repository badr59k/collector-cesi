package com.collector.messagerie_service.controller;

import com.collector.messagerie_service.PostgresDeTest;
import com.collector.messagerie_service.annonce.AnnonceContact;
import com.collector.messagerie_service.annonce.AnnoncesIndisponiblesException;
import com.collector.messagerie_service.annonce.ResolveurAnnonce;
import com.collector.messagerie_service.security.RoleCollector;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Messagerie de bout en bout : securite, controle d'appartenance, Flyway et PostgreSQL 17 isole
 * (Testcontainers). annonces-service est remplace par un {@link ResolveurAnnonce} simule : son
 * adaptateur HTTP est couvert par ResolveurAnnonceHttpTest et ResolutionAnnonceConfigTest.
 *
 * <p>Pas de transaction de test : le service appelle annonces-service hors transaction puis valide
 * ses propres transactions, comme en production. Les donnees creees sont supprimees apres chaque test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresDeTest.class)
class MessagerieIntegrationTest {

    private static final String VENDEUR = "50000000-0000-4000-8000-00000000a001";
    private static final String ACHETEUR = "b0000000-0000-4000-8000-00000000b001";
    private static final String AUTRE_ACHETEUR = "b0000000-0000-4000-8000-00000000b002";
    private static final String TIERS = "c0000000-0000-4000-8000-00000000c001";
    /** Identifiants d'annonces propres a cette classe, jamais reutilises. */
    private static final AtomicLong ANNONCES = new AtomicLong(910_000);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private ResolveurAnnonce resolveurAnnonce;

    @AfterEach
    void nettoyer() {
        jdbc.update("DELETE FROM conversation WHERE annonce_id >= 910000 AND annonce_id < 920000");
    }

    private static RequestPostProcessor en(String sub, RoleCollector... roles) {
        GrantedAuthority[] autorites = Arrays.stream(roles).map(RoleCollector::autorite).toArray(GrantedAuthority[]::new);
        return jwt().jwt(j -> j.subject(sub)).authorities(autorites);
    }

    /** Annonce simulee cote annonces-service, avec son statut et son vendeur. */
    private long annonce(String statut, String vendeurId) {
        long id = ANNONCES.incrementAndGet();
        etat(id, statut, vendeurId);
        return id;
    }

    private void etat(long annonceId, String statut, String vendeurId) {
        when(resolveurAnnonce.resoudre(annonceId)).thenReturn(Optional.of(new AnnonceContact(annonceId, statut, vendeurId)));
    }

    private ResultActions ouvrir(long annonceId, RequestPostProcessor qui) throws Exception {
        return ouvrir("{\"annonceId\":" + annonceId + "}", qui);
    }

    private ResultActions ouvrir(String json, RequestPostProcessor qui) throws Exception {
        return mockMvc.perform(post("/api/conversations").contentType(MediaType.APPLICATION_JSON).content(json).with(qui));
    }

    /** Ouvre une conversation par l'acheteur et renvoie son identifiant. */
    private long conversation(long annonceId, String acheteur) throws Exception {
        String json = ouvrir(annonceId, en(acheteur, RoleCollector.BUYER)).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private ResultActions envoyer(long conversationId, String contenu, RequestPostProcessor qui) throws Exception {
        String echappe = contenu.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r");
        return mockMvc.perform(post("/api/conversations/" + conversationId + "/messages")
                .contentType(MediaType.APPLICATION_JSON).content("{\"contenu\":\"" + echappe + "\"}").with(qui));
    }

    private long compter(String sql, Object... parametres) {
        Long nombre = jdbc.queryForObject(sql, Long.class, parametres);
        return nombre == null ? 0 : nombre;
    }

    // --- Ouverture ---

    @Test
    void acheteurOuvreUneConversationAvecLeVendeurDonneParAnnoncesService() throws Exception {
        long annonce = annonce(AnnonceContact.PUBLIEE, VENDEUR);

        // Le client tente d'imposer les participants : ignores.
        String json = ouvrir("{\"annonceId\":" + annonce + ",\"vendeurId\":\"" + TIERS + "\",\"acheteurId\":\"" + TIERS + "\"}",
                en(ACHETEUR, RoleCollector.BUYER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.annonceId").value(annonce))
                .andExpect(jsonPath("$.monRole").value("ACHETEUR"))
                .andExpect(jsonPath("$.vendeurId").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(json, "$.id")).longValue();

        assertThat(compter("SELECT count(*) FROM conversation WHERE id = ? AND annonce_id = ? AND acheteur_id = ? AND vendeur_id = ?",
                id, annonce, ACHETEUR, VENDEUR)).isEqualTo(1);
    }

    @Test
    void memeAcheteurEtMemeAnnonceRetrouventLaMemeConversation() throws Exception {
        long annonce = annonce(AnnonceContact.PUBLIEE, VENDEUR);
        long premiere = conversation(annonce, ACHETEUR);

        ouvrir(annonce, en(ACHETEUR, RoleCollector.BUYER))
                .andExpect(status().isOk())
                .andExpect(header().string("Location", "/api/conversations/" + premiere))
                .andExpect(jsonPath("$.id").value(premiere));

        assertThat(compter("SELECT count(*) FROM conversation WHERE annonce_id = ?", annonce)).isEqualTo(1);
    }

    @Test
    void unAutreAcheteurObtientUneConversationDistincte() throws Exception {
        long annonce = annonce(AnnonceContact.PUBLIEE, VENDEUR);

        long premiere = conversation(annonce, ACHETEUR);
        long seconde = conversation(annonce, AUTRE_ACHETEUR);

        assertThat(seconde).isNotEqualTo(premiere);
        assertThat(compter("SELECT count(*) FROM conversation WHERE annonce_id = ?", annonce)).isEqualTo(2);
    }

    @Test
    void leVendeurNePeutNiUsurperUnAcheteurNiSeContacter() throws Exception {
        long annonce = annonce(AnnonceContact.PUBLIEE, VENDEUR);

        ouvrir(annonce, en(VENDEUR, RoleCollector.SELLER)).andExpect(status().isForbidden());
        ouvrir(annonce, en(VENDEUR, RoleCollector.BUYER, RoleCollector.SELLER))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Contact interdit"));

        assertThat(compter("SELECT count(*) FROM conversation WHERE annonce_id = ?", annonce)).isZero();
    }

    @Test
    void leVendeurRepondDansUneConversationExistante() throws Exception {
        long id = conversation(annonce(AnnonceContact.PUBLIEE, VENDEUR), ACHETEUR);

        envoyer(id, "Oui, toujours disponible.", en(VENDEUR, RoleCollector.SELLER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.auteur").value("VENDEUR"))
                .andExpect(jsonPath("$.deMoi").value(true));
        mockMvc.perform(get("/api/conversations/" + id).with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.monRole").value("VENDEUR"));
    }

    @ParameterizedTest
    @ValueSource(strings = {AnnonceContact.EN_ATTENTE, AnnonceContact.REFUSEE})
    void annonceNonPublieeRefuseeSansReveler(String statut) throws Exception {
        long annonce = annonce(statut, VENDEUR);
        long inexistante = ANNONCES.incrementAndGet();
        when(resolveurAnnonce.resoudre(inexistante)).thenReturn(Optional.empty());

        ouvrir(annonce, en(ACHETEUR, RoleCollector.BUYER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Annonce introuvable"));
        ouvrir(inexistante, en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isNotFound());

        assertThat(compter("SELECT count(*) FROM conversation WHERE annonce_id IN (?, ?)", annonce, inexistante)).isZero();
    }

    @Test
    void annonceSansVendeurRefusee() throws Exception {
        long annonce = annonce(AnnonceContact.PUBLIEE, null);

        ouvrir(annonce, en(ACHETEUR, RoleCollector.BUYER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Conversation impossible"));
    }

    // --- Echec ferme quand annonces-service ne repond pas ---

    @Test
    void annoncesServiceIndisponibleAucuneConversationNiAucunMessage() throws Exception {
        long annonce = annonce(AnnonceContact.PUBLIEE, VENDEUR);
        long id = conversation(annonce, ACHETEUR);
        envoyer(id, "Bonjour", en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isCreated());
        long autreAnnonce = ANNONCES.incrementAndGet();
        when(resolveurAnnonce.resoudre(anyLong())).thenThrow(new AnnoncesIndisponiblesException("panne"));

        ouvrir(autreAnnonce, en(ACHETEUR, RoleCollector.BUYER))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.title").value("Service des annonces indisponible"));
        envoyer(id, "Encore la ?", en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isServiceUnavailable());

        assertThat(compter("SELECT count(*) FROM conversation WHERE annonce_id = ?", autreAnnonce)).isZero();
        assertThat(compter("SELECT count(*) FROM message WHERE conversation_id = ?", id)).isEqualTo(1);
        // L'historique, purement local, reste lisible.
        mockMvc.perform(get("/api/conversations/" + id + "/messages").with(en(ACHETEUR, RoleCollector.BUYER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    // --- Acces des tiers ---

    @Test
    void unTiersNePeutNiListerNiLireNiEcrire() throws Exception {
        long annonce = annonce(AnnonceContact.PUBLIEE, VENDEUR);
        long id = conversation(annonce, ACHETEUR);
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
        mockMvc.perform(get("/api/conversations/999999999999999999").with(en(TIERS, RoleCollector.BUYER)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Conversation introuvable"));

        assertThat(compter("SELECT count(*) FROM message WHERE conversation_id = ?", id)).isEqualTo(1);
        // Ouverture et envoi de l'acheteur seulement : jamais d'appel pour un tiers.
        verify(resolveurAnnonce, times(2)).resoudre(annonce);
    }

    // --- Messages ---

    @Test
    void messagesPersistesDansLOrdreChronologiqueEtPagines() throws Exception {
        long id = conversation(annonce(AnnonceContact.PUBLIEE, VENDEUR), ACHETEUR);
        envoyer(id, "Bonjour, toujours dispo ?", en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isCreated());
        envoyer(id, "Oui !", en(VENDEUR, RoleCollector.SELLER)).andExpect(status().isCreated());
        envoyer(id, "  <b>Super</b>\r\nmerci  ", en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isCreated());

        assertThat(compter("SELECT count(*) FROM message WHERE conversation_id = ?", id)).isEqualTo(3);
        // Texte brut normalise, stocke tel quel (aucun HTML interprete ni echappe en base).
        assertThat(compter("SELECT count(*) FROM message WHERE conversation_id = ? AND contenu = ?", id, "<b>Super</b>\nmerci"))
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
        long ancienne = conversation(annonce(AnnonceContact.PUBLIEE, VENDEUR), ACHETEUR);
        long recente = conversation(annonce(AnnonceContact.PUBLIEE, VENDEUR), ACHETEUR);
        mockMvc.perform(get("/api/conversations").with(en(ACHETEUR, RoleCollector.BUYER)))
                .andExpect(jsonPath("$.elements[*].id").value(contains((int) recente, (int) ancienne)));

        envoyer(ancienne, "Je reviens vers vous", en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isCreated());

        mockMvc.perform(get("/api/conversations").with(en(ACHETEUR, RoleCollector.BUYER)))
                .andExpect(jsonPath("$.elements[*].id").value(contains((int) ancienne, (int) recente)));
        mockMvc.perform(get("/api/conversations?taille=1").with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(jsonPath("$.elements[*].id").value(contains((int) ancienne)))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void messagesInvalidesRefusesSansRienEnregistrer() throws Exception {
        long id = conversation(annonce(AnnonceContact.PUBLIEE, VENDEUR), ACHETEUR);
        RequestPostProcessor acheteur = en(ACHETEUR, RoleCollector.BUYER);

        envoyer(id, "   ", acheteur).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Le message ne peut pas etre vide."));
        envoyer(id, "x".repeat(2001), acheteur).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Le message ne doit pas depasser 2000 caracteres."));
        envoyer(id, "Ecris-moi : jean.dupont@mail.fr", acheteur).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Message invalide"));
        envoyer(id, "Appelle le 06 12 34 56 78", acheteur).andExpect(status().isBadRequest());
        envoyer(id, "Paiement par PayPal ?", acheteur).andExpect(status().isBadRequest());

        assertThat(compter("SELECT count(*) FROM message WHERE conversation_id = ?", id)).isZero();
        envoyer(id, "x".repeat(2000), acheteur).andExpect(status().isCreated());
    }

    // --- Depublication et suppression de l'annonce (sans synchronisation entre services) ---

    @Test
    void annonceRepasseeEnAttenteLaConversationResteOuverte() throws Exception {
        long annonce = annonce(AnnonceContact.PUBLIEE, VENDEUR);
        long id = conversation(annonce, ACHETEUR);
        etat(annonce, AnnonceContact.EN_ATTENTE, VENDEUR);

        envoyer(id, "Le prix a change ?", en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isCreated());
        // Aucune nouvelle conversation sur une annonce non publiee.
        ouvrir(annonce, en(AUTRE_ACHETEUR, RoleCollector.BUYER)).andExpect(status().isNotFound());
    }

    @Test
    void annonceRefuseeOuSupprimeeConversationConserveeEnLectureSeule() throws Exception {
        long refusee = annonce(AnnonceContact.PUBLIEE, VENDEUR);
        long supprimee = annonce(AnnonceContact.PUBLIEE, VENDEUR);
        long premiere = conversation(refusee, ACHETEUR);
        long seconde = conversation(supprimee, ACHETEUR);
        envoyer(premiere, "Bonjour", en(ACHETEUR, RoleCollector.BUYER)).andExpect(status().isCreated());
        etat(refusee, AnnonceContact.REFUSEE, VENDEUR);
        when(resolveurAnnonce.resoudre(supprimee)).thenReturn(Optional.empty());

        for (long id : new long[] {premiere, seconde}) {
            envoyer(id, "Encore la ?", en(ACHETEUR, RoleCollector.BUYER))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.title").value("Conversation fermee"));
            envoyer(id, "Desole", en(VENDEUR, RoleCollector.SELLER)).andExpect(status().isConflict());
            mockMvc.perform(get("/api/conversations/" + id).with(en(ACHETEUR, RoleCollector.BUYER)))
                    .andExpect(status().isOk());
        }
        // Rien n'est supprime : aucune synchronisation ne previent la messagerie d'une suppression.
        assertThat(compter("SELECT count(*) FROM conversation WHERE id IN (?, ?)", premiere, seconde)).isEqualTo(2);
        assertThat(compter("SELECT count(*) FROM message WHERE conversation_id = ?", premiere)).isEqualTo(1);
    }

    @Test
    void unAcheteurSansRoleNeDeclencheAucunAppel() throws Exception {
        ouvrir(ANNONCES.incrementAndGet(), en(ACHETEUR, RoleCollector.SELLER)).andExpect(status().isForbidden());

        verify(resolveurAnnonce, never()).resoudre(anyLong());
    }
}
