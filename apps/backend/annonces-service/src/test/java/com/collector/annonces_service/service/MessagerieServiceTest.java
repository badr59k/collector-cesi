package com.collector.annonces_service.service;

import com.collector.annonces_service.dto.ConversationResponse;
import com.collector.annonces_service.dto.MessageResponse;
import com.collector.annonces_service.dto.PageReponse;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.model.Conversation;
import com.collector.annonces_service.model.Message;
import com.collector.annonces_service.repository.AnnonceRepository;
import com.collector.annonces_service.repository.ConversationRepository;
import com.collector.annonces_service.repository.MessageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MessagerieServiceTest {

    private static final String ACHETEUR = "b0000000-0000-4000-8000-00000000b001";
    private static final String VENDEUR = "50000000-0000-4000-8000-00000000s001";
    private static final Instant MAINTENANT = Instant.parse("2026-12-07T10:00:00Z");

    @Mock
    private AnnonceRepository annonceRepository;
    @Mock
    private ConversationRepository conversationRepository;
    @Mock
    private MessageRepository messageRepository;

    private MessagerieService service;

    @BeforeEach
    void creer() {
        service = new MessagerieService(annonceRepository, conversationRepository, messageRepository,
                new ValidateurMessage(), Clock.fixed(MAINTENANT, ZoneOffset.UTC));
    }

    private static Annonce annonce(String statut, String vendeurId) {
        Annonce annonce = new Annonce(7L, "Game Boy DMG-01", "Console de 1989", new BigDecimal("140.00"), statut);
        annonce.setVendeurId(vendeurId);
        return annonce;
    }

    private static Conversation conversation(Annonce annonce, Instant misAJourLe) {
        Conversation conversation = new Conversation();
        ReflectionTestUtils.setField(conversation, "id", 11L);
        ReflectionTestUtils.setField(conversation, "annonce", annonce);
        ReflectionTestUtils.setField(conversation, "acheteurId", ACHETEUR);
        ReflectionTestUtils.setField(conversation, "vendeurId", VENDEUR);
        ReflectionTestUtils.setField(conversation, "creeeLe", misAJourLe);
        ReflectionTestUtils.setField(conversation, "misAJourLe", misAJourLe);
        return conversation;
    }

    private static Message message(long id, String expediteur) {
        Message message = new Message(11L, expediteur, "Message " + id, MAINTENANT);
        ReflectionTestUtils.setField(message, "id", id);
        return message;
    }

    // --- Ouverture d'une conversation ---

    @ParameterizedTest
    @CsvSource({"1, true", "0, false"})
    void ouvreOuRetrouveLaConversationAvecLeVendeurDeLAnnonce(int inserees, boolean creee) {
        Annonce publiee = annonce(Annonce.STATUT_PUBLIEE, VENDEUR);
        when(annonceRepository.verrouillerEnLecture(7L, Annonce.STATUT_PUBLIEE)).thenReturn(Optional.of(publiee));
        when(conversationRepository.creerSiAbsente(7L, ACHETEUR, VENDEUR, MAINTENANT)).thenReturn(inserees);
        when(conversationRepository.trouverParAnnonceEtAcheteur(7L, ACHETEUR))
                .thenReturn(Optional.of(conversation(publiee, MAINTENANT)));

        MessagerieService.Ouverture ouverture = service.ouvrirConversation(7L, ACHETEUR);

        assertThat(ouverture.creee()).isEqualTo(creee);
        assertThat(ouverture.conversation().id()).isEqualTo(11L);
        assertThat(ouverture.conversation().monRole()).isEqualTo(ConversationResponse.ACHETEUR);
        assertThat(ouverture.conversation().annonce())
                .isEqualTo(new ConversationResponse.AnnonceResume(7L, true, "Game Boy DMG-01", new BigDecimal("140.00")));
        assertThat(ouverture.conversation().ecritureOuverte()).isTrue();
    }

    @Test
    void refuseUneAnnonceInexistanteOuNonPubliee() {
        when(annonceRepository.verrouillerEnLecture(7L, Annonce.STATUT_PUBLIEE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.ouvrirConversation(7L, ACHETEUR)).isInstanceOf(AnnonceIntrouvableException.class);
        verifyNoInteractions(conversationRepository);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void refuseUneAnnonceSansVendeurConnu(String vendeurId) {
        when(annonceRepository.verrouillerEnLecture(7L, Annonce.STATUT_PUBLIEE))
                .thenReturn(Optional.of(annonce(Annonce.STATUT_PUBLIEE, vendeurId)));

        assertThatThrownBy(() -> service.ouvrirConversation(7L, ACHETEUR)).isInstanceOf(ConversationImpossibleException.class);
        verifyNoInteractions(conversationRepository);
    }

    @Test
    void refuseDeSeContacterSoiMeme() {
        when(annonceRepository.verrouillerEnLecture(7L, Annonce.STATUT_PUBLIEE))
                .thenReturn(Optional.of(annonce(Annonce.STATUT_PUBLIEE, VENDEUR)));

        assertThatThrownBy(() -> service.ouvrirConversation(7L, VENDEUR)).isInstanceOf(ContactInterditException.class);
        verifyNoInteractions(conversationRepository);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void refuseUnUtilisateurSansIdentifiant(String sujet) {
        assertThatThrownBy(() -> service.ouvrirConversation(7L, sujet)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.consulterConversation(11L, sujet)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.listerConversations(sujet, 0, 20)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.envoyerMessage(11L, sujet, "Bonjour")).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(annonceRepository, conversationRepository, messageRepository);
    }

    // --- Lecture ---

    @Test
    void conversationDAutruiIntrouvable() {
        when(conversationRepository.trouverPourParticipant(11L, "tiers")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.consulterConversation(11L, "tiers")).isInstanceOf(ConversationIntrouvableException.class);
        assertThatThrownBy(() -> service.listerMessages(11L, "tiers", 0, 20)).isInstanceOf(ConversationIntrouvableException.class);
        verifyNoInteractions(messageRepository);
    }

    @ParameterizedTest
    @ValueSource(strings = {Annonce.STATUT_EN_ATTENTE, Annonce.STATUT_REFUSEE})
    void neDivulguePasUneAnnonceNonPublieeALAcheteurMaisLaMontreASonVendeur(String statut) {
        Conversation conversation = conversation(annonce(statut, VENDEUR), MAINTENANT);
        when(conversationRepository.trouverPourParticipant(11L, ACHETEUR)).thenReturn(Optional.of(conversation));
        when(conversationRepository.trouverPourParticipant(11L, VENDEUR)).thenReturn(Optional.of(conversation));

        ConversationResponse vueAcheteur = service.consulterConversation(11L, ACHETEUR);
        ConversationResponse vueVendeur = service.consulterConversation(11L, VENDEUR);

        assertThat(vueAcheteur.annonce()).isEqualTo(new ConversationResponse.AnnonceResume(7L, false, null, null));
        assertThat(vueVendeur.annonce().titre()).isEqualTo("Game Boy DMG-01");
        assertThat(vueVendeur.annonce().enLigne()).isFalse();
        assertThat(vueVendeur.monRole()).isEqualTo(ConversationResponse.VENDEUR);
        // Seule une annonce refusee ferme la conversation a l'ecriture.
        assertThat(vueAcheteur.ecritureOuverte()).isEqualTo(Annonce.STATUT_EN_ATTENTE.equals(statut));
    }

    @Test
    void listeLesMessagesDansLOrdreChronologiqueAvecLeurAuteur() {
        Conversation conversation = conversation(annonce(Annonce.STATUT_PUBLIEE, VENDEUR), MAINTENANT);
        when(conversationRepository.trouverPourParticipant(11L, VENDEUR)).thenReturn(Optional.of(conversation));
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
        when(conversationRepository.listerPourParticipant(ACHETEUR, attendu)).thenReturn(new PageImpl<>(
                List.of(conversation(annonce(Annonce.STATUT_PUBLIEE, VENDEUR), MAINTENANT)), attendu, 1));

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

    // --- Envoi ---

    @ParameterizedTest
    @CsvSource({ACHETEUR + ", ACHETEUR", VENDEUR + ", VENDEUR"})
    void unParticipantEnvoieUnMessageNormaliseEtDate(String expediteur, String role) {
        Conversation conversation = conversation(annonce(Annonce.STATUT_EN_ATTENTE, VENDEUR), MAINTENANT.minusSeconds(60));
        when(conversationRepository.verrouillerPourParticipant(11L, expediteur)).thenReturn(Optional.of(conversation));
        when(messageRepository.save(any(Message.class))).thenAnswer(appel -> appel.getArgument(0));

        MessageResponse envoye = service.envoyerMessage(11L, expediteur, "  Toujours disponible ?\r\n ");

        ArgumentCaptor<Message> enregistre = ArgumentCaptor.forClass(Message.class);
        verify(messageRepository).save(enregistre.capture());
        assertThat(enregistre.getValue().getContenu()).isEqualTo("Toujours disponible ?");
        assertThat(enregistre.getValue().getExpediteurId()).isEqualTo(expediteur);
        assertThat(enregistre.getValue().getConversationId()).isEqualTo(11L);
        assertThat(envoye.auteur()).isEqualTo(role);
        assertThat(envoye.deMoi()).isTrue();
        assertThat(envoye.envoyeLe()).isEqualTo(MAINTENANT);
        assertThat(conversation.getMisAJourLe()).isEqualTo(MAINTENANT);
    }

    @Test
    void laDateDUnMessageNeReculeJamaisMemeAvecUneHorlogeEnRetard() {
        Instant dernierMessage = MAINTENANT.plusSeconds(5);
        Conversation conversation = conversation(annonce(Annonce.STATUT_PUBLIEE, VENDEUR), dernierMessage);
        when(conversationRepository.verrouillerPourParticipant(11L, ACHETEUR)).thenReturn(Optional.of(conversation));
        when(messageRepository.save(any(Message.class))).thenAnswer(appel -> appel.getArgument(0));

        assertThat(service.envoyerMessage(11L, ACHETEUR, "Bonjour").envoyeLe()).isEqualTo(dernierMessage);
    }

    @Test
    void refuseUnMessageInvalideAvantToutVerrou() {
        assertThatThrownBy(() -> service.envoyerMessage(11L, ACHETEUR, "mon 06 12 34 56 78"))
                .isInstanceOf(MessageInvalideException.class);
        verifyNoInteractions(conversationRepository, messageRepository);
    }

    @Test
    void tiersNePeutPasEcrire() {
        when(conversationRepository.verrouillerPourParticipant(anyLong(), anyString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.envoyerMessage(11L, "tiers", "Bonjour"))
                .isInstanceOf(ConversationIntrouvableException.class);
        verify(messageRepository, never()).save(any());
    }

    @Test
    void annonceRefuseeConversationEnLectureSeule() {
        when(conversationRepository.verrouillerPourParticipant(11L, VENDEUR))
                .thenReturn(Optional.of(conversation(annonce(Annonce.STATUT_REFUSEE, VENDEUR), MAINTENANT)));

        assertThatThrownBy(() -> service.envoyerMessage(11L, VENDEUR, "Bonjour"))
                .isInstanceOf(ConversationFermeeException.class);
        verify(messageRepository, never()).save(any());
    }
}
