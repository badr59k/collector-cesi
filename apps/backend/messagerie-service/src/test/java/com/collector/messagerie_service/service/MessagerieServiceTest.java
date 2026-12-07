package com.collector.messagerie_service.service;

import com.collector.messagerie_service.annonce.AnnonceContact;
import com.collector.messagerie_service.annonce.AnnoncesIndisponiblesException;
import com.collector.messagerie_service.annonce.ResolveurAnnonce;
import com.collector.messagerie_service.dto.ConversationResponse;
import com.collector.messagerie_service.dto.MessageResponse;
import com.collector.messagerie_service.dto.PageReponse;
import com.collector.messagerie_service.model.Conversation;
import com.collector.messagerie_service.model.Message;
import com.collector.messagerie_service.repository.ConversationRepository;
import com.collector.messagerie_service.repository.MessageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MessagerieServiceTest {

    private static final String ACHETEUR = "b0000000-0000-4000-8000-00000000b001";
    private static final String VENDEUR = "50000000-0000-4000-8000-00000000a001";
    private static final Instant MAINTENANT = Instant.parse("2026-12-07T10:00:00Z");
    private static final ConversationResponse CONVERSATION_OUVERTE =
            new ConversationResponse(11L, 7L, ConversationResponse.ACHETEUR, MAINTENANT, MAINTENANT);

    @Mock
    private ConversationRepository conversationRepository;
    @Mock
    private MessageRepository messageRepository;
    @Mock
    private MessagerieTransactions transactions;
    @Mock
    private ResolveurAnnonce resolveurAnnonce;

    private MessagerieService service;

    @BeforeEach
    void creer() {
        service = new MessagerieService(conversationRepository, messageRepository, transactions, resolveurAnnonce,
                new ValidateurMessage(), Clock.fixed(MAINTENANT, ZoneOffset.UTC));
    }

    private static AnnonceContact annonce(String statut, String vendeurId) {
        return new AnnonceContact(7L, statut, vendeurId);
    }

    private static Conversation conversation(String vendeurId) {
        Conversation conversation = new Conversation();
        ReflectionTestUtils.setField(conversation, "id", 11L);
        ReflectionTestUtils.setField(conversation, "annonceId", 7L);
        ReflectionTestUtils.setField(conversation, "acheteurId", ACHETEUR);
        ReflectionTestUtils.setField(conversation, "vendeurId", vendeurId);
        ReflectionTestUtils.setField(conversation, "creeeLe", MAINTENANT);
        ReflectionTestUtils.setField(conversation, "misAJourLe", MAINTENANT);
        return conversation;
    }

    private static Message message(long id, String expediteur) {
        Message message = new Message(11L, expediteur, "Message " + id, MAINTENANT);
        ReflectionTestUtils.setField(message, "id", id);
        return message;
    }

    // --- Ouverture : le vendeur vient toujours d'annonces-service ---

    @Test
    void ouvreLaConversationAvecLeVendeurDonneParAnnoncesService() {
        when(resolveurAnnonce.resoudre(7L)).thenReturn(Optional.of(annonce(AnnonceContact.PUBLIEE, VENDEUR)));
        OuvertureConversation attendue = new OuvertureConversation(CONVERSATION_OUVERTE, true);
        when(transactions.ouvrir(7L, ACHETEUR, VENDEUR, MAINTENANT)).thenReturn(attendue);

        assertThat(service.ouvrirConversation(7L, ACHETEUR)).isEqualTo(attendue);
    }

    @ParameterizedTest
    @ValueSource(strings = {AnnonceContact.EN_ATTENTE, AnnonceContact.REFUSEE})
    void refuseUneAnnonceNonPubliee(String statut) {
        when(resolveurAnnonce.resoudre(7L)).thenReturn(Optional.of(annonce(statut, VENDEUR)));

        assertThatThrownBy(() -> service.ouvrirConversation(7L, ACHETEUR)).isInstanceOf(AnnonceIntrouvableException.class);
        verifyNoInteractions(transactions);
    }

    @Test
    void refuseUneAnnonceInexistante() {
        when(resolveurAnnonce.resoudre(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.ouvrirConversation(7L, ACHETEUR)).isInstanceOf(AnnonceIntrouvableException.class);
        verifyNoInteractions(transactions);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void refuseUneAnnonceSansVendeurConnu(String vendeurId) {
        when(resolveurAnnonce.resoudre(7L)).thenReturn(Optional.of(annonce(AnnonceContact.PUBLIEE, vendeurId)));

        assertThatThrownBy(() -> service.ouvrirConversation(7L, ACHETEUR)).isInstanceOf(ConversationImpossibleException.class);
        verifyNoInteractions(transactions);
    }

    @Test
    void refuseDeSeContacterSoiMeme() {
        when(resolveurAnnonce.resoudre(7L)).thenReturn(Optional.of(annonce(AnnonceContact.PUBLIEE, VENDEUR)));

        assertThatThrownBy(() -> service.ouvrirConversation(7L, VENDEUR)).isInstanceOf(ContactInterditException.class);
        verifyNoInteractions(transactions);
    }

    @Test
    void echecFermeSiAnnoncesServiceNeRepondPasALOuverture() {
        when(resolveurAnnonce.resoudre(7L)).thenThrow(new AnnoncesIndisponiblesException("panne"));

        assertThatThrownBy(() -> service.ouvrirConversation(7L, ACHETEUR)).isInstanceOf(AnnoncesIndisponiblesException.class);
        verifyNoInteractions(transactions);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void refuseUnUtilisateurSansIdentifiant(String sujet) {
        assertThatThrownBy(() -> service.ouvrirConversation(7L, sujet)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.consulterConversation(11L, sujet)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.listerConversations(sujet, 0, 20)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.envoyerMessage(11L, sujet, "Bonjour")).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(resolveurAnnonce, conversationRepository, messageRepository, transactions);
    }

    // --- Lecture : purement locale, sans appel a annonces-service ---

    @Test
    void conversationDAutruiIntrouvable() {
        when(conversationRepository.trouverPourParticipant(11L, "tiers")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.consulterConversation(11L, "tiers")).isInstanceOf(ConversationIntrouvableException.class);
        assertThatThrownBy(() -> service.listerMessages(11L, "tiers", 0, 20)).isInstanceOf(ConversationIntrouvableException.class);
        verifyNoInteractions(messageRepository, resolveurAnnonce);
    }

    @Test
    void chaqueParticipantVoitSonRoleSansIdentifiantKeycloak() {
        when(conversationRepository.trouverPourParticipant(11L, ACHETEUR)).thenReturn(Optional.of(conversation(VENDEUR)));
        when(conversationRepository.trouverPourParticipant(11L, VENDEUR)).thenReturn(Optional.of(conversation(VENDEUR)));

        assertThat(service.consulterConversation(11L, ACHETEUR))
                .isEqualTo(new ConversationResponse(11L, 7L, ConversationResponse.ACHETEUR, MAINTENANT, MAINTENANT));
        assertThat(service.consulterConversation(11L, VENDEUR).monRole()).isEqualTo(ConversationResponse.VENDEUR);
        verifyNoInteractions(resolveurAnnonce);
    }

    @Test
    void listeLesMessagesDansLOrdreChronologiqueAvecLeurAuteur() {
        when(conversationRepository.trouverPourParticipant(11L, VENDEUR)).thenReturn(Optional.of(conversation(VENDEUR)));
        Pageable attendu = PageRequest.of(1, 2, Sort.by(Sort.Order.asc("creeLe"), Sort.Order.asc("id")));
        when(messageRepository.findByConversationId(11L, attendu))
                .thenReturn(new PageImpl<>(List.of(message(3, ACHETEUR), message(4, VENDEUR)), attendu, 5));

        PageReponse<MessageResponse> page = service.listerMessages(11L, VENDEUR, 1, 2);

        assertThat(page.elements()).extracting(MessageResponse::id).containsExactly(3L, 4L);
        assertThat(page.elements()).extracting(MessageResponse::auteur)
                .containsExactly(ConversationResponse.ACHETEUR, ConversationResponse.VENDEUR);
        assertThat(page.elements()).extracting(MessageResponse::deMoi).containsExactly(false, true);
        assertThat(page).extracting(PageReponse::page, PageReponse::taille, PageReponse::totalElements, PageReponse::totalPages)
                .containsExactly(1, 2, 5L, 3);
    }

    @Test
    void listeMesConversationsLesPlusRecentesDAbord() {
        Pageable attendu = PageRequest.of(0, 20, Sort.by(Sort.Order.desc("misAJourLe"), Sort.Order.desc("id")));
        when(conversationRepository.listerPourParticipant(ACHETEUR, attendu))
                .thenReturn(new PageImpl<>(List.of(conversation(VENDEUR)), attendu, 1));

        PageReponse<ConversationResponse> page = service.listerConversations(ACHETEUR, 0, 20);

        assertThat(page.elements()).extracting(ConversationResponse::id).containsExactly(11L);
        assertThat(page.totalElements()).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"-1, 20", "0, 0", "0, 51", "0, -5"})
    void refuseUnePaginationHorsBornesSansInterrogerLaBase(int page, int taille) {
        assertThatThrownBy(() -> service.listerConversations(ACHETEUR, page, taille))
                .isInstanceOf(PaginationInvalideException.class);
        assertThatThrownBy(() -> service.listerMessages(11L, ACHETEUR, page, taille))
                .isInstanceOf(PaginationInvalideException.class);
        verifyNoInteractions(conversationRepository, messageRepository);
    }

    @Test
    void accepteLesBornesDePagination() {
        assertThat(MessagerieService.pagination(0, 1, Sort.unsorted()).getPageSize()).isEqualTo(1);
        assertThat(MessagerieService.pagination(3, MessagerieService.TAILLE_PAGE_MAX, Sort.unsorted()).getPageSize())
                .isEqualTo(50);
    }

    // --- Envoi : annonce reverifiee aupres d'annonces-service ---

    @ParameterizedTest
    @ValueSource(strings = {AnnonceContact.PUBLIEE, AnnonceContact.EN_ATTENTE})
    void envoieTantQueLAnnonceNEstNiRefuseeNiSupprimee(String statut) {
        when(conversationRepository.trouverPourParticipant(11L, ACHETEUR)).thenReturn(Optional.of(conversation(VENDEUR)));
        when(resolveurAnnonce.resoudre(7L)).thenReturn(Optional.of(annonce(statut, VENDEUR)));
        MessageResponse attendu = new MessageResponse(31L, ConversationResponse.ACHETEUR, true, "Toujours disponible ?", MAINTENANT);
        when(transactions.enregistrerMessage(11L, ACHETEUR, "Toujours disponible ?", MAINTENANT)).thenReturn(attendu);

        assertThat(service.envoyerMessage(11L, ACHETEUR, "  Toujours disponible ?\r\n ")).isEqualTo(attendu);
    }

    @Test
    void annonceSupprimeeConversationEnLectureSeule() {
        when(conversationRepository.trouverPourParticipant(11L, ACHETEUR)).thenReturn(Optional.of(conversation(VENDEUR)));
        when(resolveurAnnonce.resoudre(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.envoyerMessage(11L, ACHETEUR, "Bonjour")).isInstanceOf(ConversationFermeeException.class);
        verifyNoInteractions(transactions);
    }

    @Test
    void annonceRefuseeConversationEnLectureSeule() {
        when(conversationRepository.trouverPourParticipant(11L, VENDEUR)).thenReturn(Optional.of(conversation(VENDEUR)));
        when(resolveurAnnonce.resoudre(7L)).thenReturn(Optional.of(annonce(AnnonceContact.REFUSEE, VENDEUR)));

        assertThatThrownBy(() -> service.envoyerMessage(11L, VENDEUR, "Bonjour")).isInstanceOf(ConversationFermeeException.class);
        verifyNoInteractions(transactions);
    }

    @Test
    void vendeurDeLAnnonceDifferentConversationEnLectureSeule() {
        when(conversationRepository.trouverPourParticipant(11L, ACHETEUR)).thenReturn(Optional.of(conversation(VENDEUR)));
        when(resolveurAnnonce.resoudre(7L)).thenReturn(Optional.of(annonce(AnnonceContact.PUBLIEE, "autre-vendeur")));

        assertThatThrownBy(() -> service.envoyerMessage(11L, ACHETEUR, "Bonjour")).isInstanceOf(ConversationFermeeException.class);
        verifyNoInteractions(transactions);
    }

    @Test
    void echecFermeSiAnnoncesServiceNeRepondPasALEnvoi() {
        when(conversationRepository.trouverPourParticipant(11L, ACHETEUR)).thenReturn(Optional.of(conversation(VENDEUR)));
        when(resolveurAnnonce.resoudre(7L)).thenThrow(new AnnoncesIndisponiblesException("delai depasse"));

        assertThatThrownBy(() -> service.envoyerMessage(11L, ACHETEUR, "Bonjour")).isInstanceOf(AnnoncesIndisponiblesException.class);
        verifyNoInteractions(transactions);
    }

    @Test
    void refuseUnMessageInvalideAvantToutAppel() {
        assertThatThrownBy(() -> service.envoyerMessage(11L, ACHETEUR, "mon 06 12 34 56 78"))
                .isInstanceOf(MessageInvalideException.class);
        verifyNoInteractions(conversationRepository, resolveurAnnonce, transactions);
    }

    @Test
    void unTiersNeDeclencheAucunAppelAAnnoncesService() {
        when(conversationRepository.trouverPourParticipant(11L, "tiers")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.envoyerMessage(11L, "tiers", "Bonjour")).isInstanceOf(ConversationIntrouvableException.class);
        verifyNoInteractions(resolveurAnnonce, transactions);
    }
}
