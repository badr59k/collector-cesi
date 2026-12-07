package com.collector.annonces_service.controller;

import com.collector.annonces_service.config.SecurityConfig;
import com.collector.annonces_service.dto.ConversationResponse;
import com.collector.annonces_service.dto.MessageResponse;
import com.collector.annonces_service.dto.PageReponse;
import com.collector.annonces_service.security.RoleCollector;
import com.collector.annonces_service.service.AnnonceIntrouvableException;
import com.collector.annonces_service.service.ContactInterditException;
import com.collector.annonces_service.service.ConversationFermeeException;
import com.collector.annonces_service.service.ConversationImpossibleException;
import com.collector.annonces_service.service.ConversationIntrouvableException;
import com.collector.annonces_service.service.MessageInvalideException;
import com.collector.annonces_service.service.MessagerieService;
import com.collector.annonces_service.service.PaginationInvalideException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Routes de la messagerie a travers la vraie chaine de securite : JWT obligatoire, roles,
 * identite issue du claim "sub", validation et traduction des erreurs. Le service est simule ;
 * l'appartenance en base est couverte par MessagerieIntegrationTest.
 */
@WebMvcTest(ConversationController.class)
@Import(SecurityConfig.class)
class ConversationControllerTest {

    private static final String ACHETEUR = "b0000000-0000-4000-8000-00000000b001";
    private static final Instant DATE = Instant.parse("2026-12-07T10:00:00Z");
    private static final ConversationResponse CONVERSATION = new ConversationResponse(11L,
            new ConversationResponse.AnnonceResume(7L, true, "Game Boy DMG-01", new BigDecimal("140.00")),
            ConversationResponse.ACHETEUR, true, DATE, DATE);
    private static final MessageResponse MESSAGE =
            new MessageResponse(31L, ConversationResponse.ACHETEUR, true, "<b>Bonjour</b>", DATE);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MessagerieService messagerieService;

    private static RequestPostProcessor en(RoleCollector role) {
        return jwt().jwt(j -> j.subject(ACHETEUR)).authorities(role.autorite());
    }

    private static MockHttpServletRequestBuilder ouvrir(String json) {
        return post("/api/conversations").contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private static MockHttpServletRequestBuilder envoyer(String json) {
        return post("/api/conversations/11/messages").contentType(MediaType.APPLICATION_JSON).content(json);
    }

    // --- Authentification et roles ---

    @Test
    void toutesLesRoutesExigentUnJeton() throws Exception {
        mockMvc.perform(ouvrir("{\"annonceId\":7}")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/conversations")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/conversations/11")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/conversations/11/messages")).andExpect(status().isUnauthorized());
        mockMvc.perform(envoyer("{\"contenu\":\"Bonjour\"}")).andExpect(status().isUnauthorized());

        verifyNoInteractions(messagerieService);
    }

    @Test
    void unJetonMalformeEstRefuse() throws Exception {
        mockMvc.perform(ouvrir("{\"annonceId\":7}").header("Authorization", "Bearer pas-un-jwt"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/conversations/11/messages").header("Authorization", "Bearer pas-un-jwt"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(messagerieService);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCollector.class, names = {"SELLER", "ADMIN"})
    void seulUnAcheteurOuvreUneConversation(RoleCollector role) throws Exception {
        mockMvc.perform(ouvrir("{\"annonceId\":7}").with(en(role))).andExpect(status().isForbidden());

        verifyNoInteractions(messagerieService);
    }

    @Test
    void unJetonSansRoleCollectorEstRefuse() throws Exception {
        mockMvc.perform(get("/api/conversations").with(jwt())).andExpect(status().isForbidden());
        mockMvc.perform(envoyer("{\"contenu\":\"Bonjour\"}").with(jwt())).andExpect(status().isForbidden());

        verifyNoInteractions(messagerieService);
    }

    @Test
    void methodesEtRoutesNonDeclareesRefusees() throws Exception {
        mockMvc.perform(delete("/api/conversations/11").with(en(RoleCollector.BUYER))).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/conversations/11/messages").with(en(RoleCollector.BUYER))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/conversations/abc").with(en(RoleCollector.BUYER))).andExpect(status().isForbidden());

        verifyNoInteractions(messagerieService);
    }

    // --- Ouverture ---

    @Test
    void nouvelleConversation201AvecLocation() throws Exception {
        when(messagerieService.ouvrirConversation(7L, ACHETEUR)).thenReturn(new MessagerieService.Ouverture(CONVERSATION, true));

        mockMvc.perform(ouvrir("{\"annonceId\":7}").with(en(RoleCollector.BUYER)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/conversations/11"))
                .andExpect(jsonPath("$.id").value(11))
                .andExpect(jsonPath("$.annonce.titre").value("Game Boy DMG-01"))
                .andExpect(jsonPath("$.monRole").value("ACHETEUR"))
                .andExpect(jsonPath("$.creeeLe").value("2026-12-07T10:00:00Z"))
                .andExpect(jsonPath("$.acheteurId").doesNotExist())
                .andExpect(jsonPath("$.vendeurId").doesNotExist());
    }

    @Test
    void conversationExistante200AvecLaMemeLocation() throws Exception {
        when(messagerieService.ouvrirConversation(7L, ACHETEUR)).thenReturn(new MessagerieService.Ouverture(CONVERSATION, false));

        mockMvc.perform(ouvrir("{\"annonceId\":7}").with(en(RoleCollector.BUYER)))
                .andExpect(status().isOk())
                .andExpect(header().string("Location", "/api/conversations/11"))
                .andExpect(jsonPath("$.id").value(11));
    }

    @Test
    void participantsDuCorpsIgnoresLAcheteurVientDuJeton() throws Exception {
        when(messagerieService.ouvrirConversation(7L, ACHETEUR)).thenReturn(new MessagerieService.Ouverture(CONVERSATION, true));

        mockMvc.perform(ouvrir("{\"annonceId\":7,\"acheteurId\":\"pirate\",\"vendeurId\":\"" + ACHETEUR + "\"}")
                        .with(en(RoleCollector.BUYER)))
                .andExpect(status().isCreated());

        verify(messagerieService).ouvrirConversation(7L, ACHETEUR);
    }

    @Test
    void annonceIdObligatoireEtPositif() throws Exception {
        mockMvc.perform(ouvrir("{}").with(en(RoleCollector.BUYER)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Certains champs de la requete sont invalides."))
                .andExpect(jsonPath("$.erreurs[0].champ").value("annonceId"));
        mockMvc.perform(ouvrir("{\"annonceId\":0}").with(en(RoleCollector.BUYER)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(ouvrir("{\"annonceId\":\"sept\"}").with(en(RoleCollector.BUYER)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Le corps de la requete n'est pas un JSON valide."));

        verifyNoInteractions(messagerieService);
    }

    @Test
    void erreursDOuvertureTraduites() throws Exception {
        when(messagerieService.ouvrirConversation(1L, ACHETEUR)).thenThrow(new AnnonceIntrouvableException(1L));
        when(messagerieService.ouvrirConversation(2L, ACHETEUR)).thenThrow(new ConversationImpossibleException(2L));
        when(messagerieService.ouvrirConversation(3L, ACHETEUR)).thenThrow(new ContactInterditException(3L));

        mockMvc.perform(ouvrir("{\"annonceId\":1}").with(en(RoleCollector.BUYER)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Annonce introuvable"));
        mockMvc.perform(ouvrir("{\"annonceId\":2}").with(en(RoleCollector.BUYER)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Conversation impossible"));
        mockMvc.perform(ouvrir("{\"annonceId\":3}").with(en(RoleCollector.BUYER)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Contact interdit"));
    }

    // --- Lecture ---

    @ParameterizedTest
    @EnumSource(RoleCollector.class)
    void toutParticipantLitSesConversations(RoleCollector role) throws Exception {
        when(messagerieService.listerConversations(ACHETEUR, 0, 20))
                .thenReturn(new PageReponse<>(List.of(CONVERSATION), 0, 20, 1, 1));

        mockMvc.perform(get("/api/conversations").with(en(role)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elements[0].id").value(11))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void conversationDAutruiOuInexistante404() throws Exception {
        when(messagerieService.consulterConversation(11L, ACHETEUR)).thenThrow(new ConversationIntrouvableException(11L));
        when(messagerieService.listerMessages(11L, ACHETEUR, 0, 20)).thenThrow(new ConversationIntrouvableException(11L));

        mockMvc.perform(get("/api/conversations/11").with(en(RoleCollector.BUYER)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Conversation introuvable"));
        mockMvc.perform(get("/api/conversations/11/messages").with(en(RoleCollector.BUYER)))
                .andExpect(status().isNotFound());
    }

    @Test
    void paginationTransmiseEtBornee() throws Exception {
        when(messagerieService.listerMessages(11L, ACHETEUR, 2, 50))
                .thenReturn(new PageReponse<>(List.of(MESSAGE), 2, 50, 101, 3));
        when(messagerieService.listerMessages(11L, ACHETEUR, 0, 500))
                .thenThrow(new PaginationInvalideException("La taille de page doit etre comprise entre 1 et 50."));

        mockMvc.perform(get("/api/conversations/11/messages?page=2&taille=50").with(en(RoleCollector.SELLER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elements[0].contenu").value("<b>Bonjour</b>"))
                .andExpect(jsonPath("$.page").value(2));
        mockMvc.perform(get("/api/conversations/11/messages?taille=500").with(en(RoleCollector.SELLER)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Pagination invalide"));
        mockMvc.perform(get("/api/conversations/11/messages?page=abc").with(en(RoleCollector.SELLER)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Un parametre de la requete n'a pas le bon format."));
    }

    // --- Envoi ---

    @Test
    void messageEnvoye201EnTexteBrut() throws Exception {
        when(messagerieService.envoyerMessage(11L, ACHETEUR, "<b>Bonjour</b>")).thenReturn(MESSAGE);

        mockMvc.perform(envoyer("{\"contenu\":\"<b>Bonjour</b>\",\"expediteurId\":\"pirate\"}").with(en(RoleCollector.BUYER)))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.contenu").value("<b>Bonjour</b>"))
                .andExpect(jsonPath("$.deMoi").value(true))
                .andExpect(jsonPath("$.expediteurId").doesNotExist());

        verify(messagerieService).envoyerMessage(11L, ACHETEUR, "<b>Bonjour</b>");
    }

    @Test
    void erreursDEnvoiTraduites() throws Exception {
        when(messagerieService.envoyerMessage(anyLong(), anyString(), anyString()))
                .thenThrow(new MessageInvalideException("Le message ne peut pas etre vide."));

        mockMvc.perform(envoyer("{}").with(en(RoleCollector.BUYER)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erreurs[0].message").value("Le contenu du message est obligatoire."));
        mockMvc.perform(envoyer("{\"contenu\":\" \"}").with(en(RoleCollector.BUYER)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Message invalide"))
                .andExpect(jsonPath("$.detail").value("Le message ne peut pas etre vide."));
    }

    @Test
    void conversationFermee409() throws Exception {
        when(messagerieService.envoyerMessage(11L, ACHETEUR, "Bonjour")).thenThrow(new ConversationFermeeException(11L));

        mockMvc.perform(envoyer("{\"contenu\":\"Bonjour\"}").with(en(RoleCollector.BUYER)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Conversation fermee"));
    }
}
