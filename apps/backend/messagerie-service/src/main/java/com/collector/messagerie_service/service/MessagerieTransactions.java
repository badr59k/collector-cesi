package com.collector.messagerie_service.service;

import com.collector.messagerie_service.dto.ConversationResponse;
import com.collector.messagerie_service.dto.MessageResponse;
import com.collector.messagerie_service.model.Conversation;
import com.collector.messagerie_service.model.Message;
import com.collector.messagerie_service.repository.ConversationRepository;
import com.collector.messagerie_service.repository.MessageRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Transactions PostgreSQL courtes de la messagerie. Aucun appel reseau n'a lieu ici : l'annonce
 * est resolue aupres d'annonces-service AVANT, par {@link MessagerieService}, sans connexion ni
 * verrou tenus pendant l'appel HTTP.
 */
@Component
public class MessagerieTransactions {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;

    public MessagerieTransactions(ConversationRepository conversationRepository, MessageRepository messageRepository) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
    }

    /**
     * Cree la conversation si elle n'existe pas (INSERT ... ON CONFLICT DO NOTHING) puis la relit :
     * deux demandes simultanees aboutissent a la meme conversation, sans erreur.
     *
     * @param vendeurId vendeur donne par annonces-service, jamais par le client
     */
    @Transactional
    public OuvertureConversation ouvrir(long annonceId, String acheteurId, String vendeurId, Instant maintenant) {
        boolean creee = conversationRepository.creerSiAbsente(annonceId, acheteurId, vendeurId, maintenant) == 1;
        Conversation conversation = conversationRepository.findByAnnonceIdAndAcheteurId(annonceId, acheteurId)
                .orElseThrow(() -> new IllegalStateException("Conversation absente apres son insertion"));
        return new OuvertureConversation(ConversationResponse.depuis(conversation, acheteurId), creee);
    }

    /**
     * Enregistre un message deja valide. La conversation est verrouillee (et l'appartenance
     * reverifiee) : les envois simultanes sont enregistres l'un apres l'autre, et la date d'un
     * message n'est jamais anterieure a celle du precedent, meme avec un decalage d'horloge
     * entre instances.
     *
     * @throws ConversationIntrouvableException conversation inexistante ou d'autrui
     */
    @Transactional
    public MessageResponse enregistrerMessage(long id, String expediteurId, String texte, Instant maintenant) {
        Conversation conversation = conversationRepository.verrouillerPourParticipant(id, expediteurId)
                .orElseThrow(() -> new ConversationIntrouvableException(id));
        Instant date = maintenant.isBefore(conversation.getMisAJourLe()) ? conversation.getMisAJourLe() : maintenant;
        Message message = messageRepository.save(new Message(id, expediteurId, texte, date));
        conversation.marquerActivite(date);
        return MessageResponse.depuis(message, conversation, expediteurId);
    }
}
