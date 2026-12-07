package com.collector.messagerie_service.service;

import com.collector.messagerie_service.dto.ConversationResponse;
import com.collector.messagerie_service.dto.MessageResponse;
import com.collector.messagerie_service.model.Conversation;
import com.collector.messagerie_service.model.Message;
import com.collector.messagerie_service.repository.ConversationRepository;
import com.collector.messagerie_service.repository.MessageRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MessagerieTransactionsTest {

    private static final String ACHETEUR = "b0000000-0000-4000-8000-00000000b001";
    private static final String VENDEUR = "50000000-0000-4000-8000-00000000a001";
    private static final Instant MAINTENANT = Instant.parse("2026-12-07T10:00:00Z");

    @Mock
    private ConversationRepository conversationRepository;
    @Mock
    private MessageRepository messageRepository;

    @InjectMocks
    private MessagerieTransactions transactions;

    private static Conversation conversation(Instant misAJourLe) {
        Conversation conversation = new Conversation();
        ReflectionTestUtils.setField(conversation, "id", 11L);
        ReflectionTestUtils.setField(conversation, "annonceId", 7L);
        ReflectionTestUtils.setField(conversation, "acheteurId", ACHETEUR);
        ReflectionTestUtils.setField(conversation, "vendeurId", VENDEUR);
        ReflectionTestUtils.setField(conversation, "creeeLe", misAJourLe);
        ReflectionTestUtils.setField(conversation, "misAJourLe", misAJourLe);
        return conversation;
    }

    @ParameterizedTest
    @CsvSource({"1, true", "0, false"})
    void ouvreOuRetrouveLaConversation(int inserees, boolean creee) {
        when(conversationRepository.creerSiAbsente(7L, ACHETEUR, VENDEUR, MAINTENANT)).thenReturn(inserees);
        when(conversationRepository.findByAnnonceIdAndAcheteurId(7L, ACHETEUR)).thenReturn(Optional.of(conversation(MAINTENANT)));

        OuvertureConversation ouverture = transactions.ouvrir(7L, ACHETEUR, VENDEUR, MAINTENANT);

        assertThat(ouverture.creee()).isEqualTo(creee);
        assertThat(ouverture.conversation())
                .isEqualTo(new ConversationResponse(11L, 7L, ConversationResponse.ACHETEUR, MAINTENANT, MAINTENANT));
    }

    @Test
    void conversationAbsenteApresInsertionEstUneAnomalie() {
        when(conversationRepository.creerSiAbsente(7L, ACHETEUR, VENDEUR, MAINTENANT)).thenReturn(0);
        when(conversationRepository.findByAnnonceIdAndAcheteurId(7L, ACHETEUR)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transactions.ouvrir(7L, ACHETEUR, VENDEUR, MAINTENANT)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void enregistreLeMessageEtLActiviteDeLaConversation() {
        Conversation conversation = conversation(MAINTENANT.minusSeconds(60));
        when(conversationRepository.verrouillerPourParticipant(11L, VENDEUR)).thenReturn(Optional.of(conversation));
        when(messageRepository.save(any(Message.class))).thenAnswer(appel -> appel.getArgument(0));

        MessageResponse envoye = transactions.enregistrerMessage(11L, VENDEUR, "Oui, toujours disponible.", MAINTENANT);

        ArgumentCaptor<Message> enregistre = ArgumentCaptor.forClass(Message.class);
        verify(messageRepository).save(enregistre.capture());
        assertThat(enregistre.getValue().getConversationId()).isEqualTo(11L);
        assertThat(enregistre.getValue().getExpediteurId()).isEqualTo(VENDEUR);
        assertThat(envoye.auteur()).isEqualTo(ConversationResponse.VENDEUR);
        assertThat(envoye.deMoi()).isTrue();
        assertThat(envoye.envoyeLe()).isEqualTo(MAINTENANT);
        assertThat(conversation.getMisAJourLe()).isEqualTo(MAINTENANT);
    }

    @Test
    void laDateDUnMessageNeReculeJamaisMemeAvecUneHorlogeEnRetard() {
        Instant dernierMessage = MAINTENANT.plusSeconds(5);
        when(conversationRepository.verrouillerPourParticipant(11L, ACHETEUR)).thenReturn(Optional.of(conversation(dernierMessage)));
        when(messageRepository.save(any(Message.class))).thenAnswer(appel -> appel.getArgument(0));

        assertThat(transactions.enregistrerMessage(11L, ACHETEUR, "Bonjour", MAINTENANT).envoyeLe()).isEqualTo(dernierMessage);
    }

    @Test
    void reverifieLAppartenanceSousVerrou() {
        when(conversationRepository.verrouillerPourParticipant(11L, "tiers")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transactions.enregistrerMessage(11L, "tiers", "Bonjour", MAINTENANT))
                .isInstanceOf(ConversationIntrouvableException.class);
        verify(messageRepository, never()).save(any());
    }
}
