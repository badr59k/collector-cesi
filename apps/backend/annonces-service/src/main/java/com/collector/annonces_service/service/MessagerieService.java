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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;

/**
 * Messagerie entre un acheteur et le vendeur d'une annonce.
 *
 * <p>Identites : l'utilisateur est toujours le claim "sub" du JWT valide ; le vendeur d'une
 * conversation est copie depuis annonce.vendeur_id. Aucun identifiant de participant n'est lu
 * dans la requete.
 *
 * <p>Acces : chaque lecture ou ecriture filtre sur le participant en base. Une conversation
 * d'autrui est traitee comme inexistante (404), quel que soit le role de l'appelant.
 *
 * <p>Politique de la V1 :
 * <ul>
 *   <li>ouverture : seulement sur une annonce PUBLIEE avec un vendeur connu, jamais sur la sienne ;</li>
 *   <li>annonce repassee EN_ATTENTE (modification, photos) : la conversation reste ouverte ;</li>
 *   <li>annonce REFUSEE : conversation en lecture seule (409 a l'envoi) ;</li>
 *   <li>annonce supprimee : ses conversations et leurs messages sont supprimes (cascade SQL).</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class MessagerieService {

    static final int TAILLE_PAGE_DEFAUT = 20;
    static final int TAILLE_PAGE_MAX = 50;

    /** Conversations les plus recemment actives d'abord ; ordre stable a date egale. */
    private static final Sort TRI_CONVERSATIONS = Sort.by(Sort.Order.desc("misAJourLe"), Sort.Order.desc("id"));

    /** Messages dans l'ordre chronologique ; ordre stable a date egale. */
    private static final Sort TRI_MESSAGES = Sort.by(Sort.Order.asc("creeLe"), Sort.Order.asc("id"));

    /** Resultat d'une ouverture : la conversation, et si elle vient d'etre creee. */
    public record Ouverture(ConversationResponse conversation, boolean creee) {
    }

    private final AnnonceRepository annonceRepository;
    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final ValidateurMessage validateur;
    private final Clock horloge;

    @Autowired
    public MessagerieService(AnnonceRepository annonceRepository, ConversationRepository conversationRepository,
                             MessageRepository messageRepository, ValidateurMessage validateur) {
        this(annonceRepository, conversationRepository, messageRepository, validateur, Clock.systemUTC());
    }

    MessagerieService(AnnonceRepository annonceRepository, ConversationRepository conversationRepository,
                      MessageRepository messageRepository, ValidateurMessage validateur, Clock horloge) {
        this.annonceRepository = annonceRepository;
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.validateur = validateur;
        this.horloge = horloge;
    }

    /**
     * Ouvre la conversation de l'acheteur sur une annonce, ou retrouve celle qui existe deja.
     *
     * <p>L'annonce est verrouillee en lecture (FOR SHARE) : elle ne peut pas etre supprimee ni
     * changer de statut pendant l'operation. L'insertion est idempotente (ON CONFLICT DO NOTHING) :
     * deux demandes simultanees aboutissent a la meme conversation, sans erreur.
     *
     * @throws AnnonceIntrouvableException      annonce inexistante ou non publiee (404)
     * @throws ConversationImpossibleException  annonce sans vendeur connu (409)
     * @throws ContactInterditException         l'acheteur est le vendeur de l'annonce (403)
     */
    @Transactional
    public Ouverture ouvrirConversation(long annonceId, String acheteurId) {
        exigerUtilisateur(acheteurId);
        Annonce annonce = annonceRepository.verrouillerEnLecture(annonceId, Annonce.STATUT_PUBLIEE)
                .orElseThrow(() -> new AnnonceIntrouvableException(annonceId));
        String vendeurId = annonce.getVendeurId();
        if (!StringUtils.hasText(vendeurId)) {
            throw new ConversationImpossibleException(annonceId);
        }
        if (vendeurId.equals(acheteurId)) {
            throw new ContactInterditException(annonceId);
        }
        boolean creee = conversationRepository.creerSiAbsente(annonceId, acheteurId, vendeurId,
                Instant.now(horloge)) == 1;
        Conversation conversation = conversationRepository.trouverParAnnonceEtAcheteur(annonceId, acheteurId)
                .orElseThrow(() -> new IllegalStateException("Conversation absente apres son insertion"));
        return new Ouverture(ConversationResponse.depuis(conversation, acheteurId), creee);
    }

    /** Conversations de l'utilisateur (acheteur ou vendeur), les plus recemment actives d'abord. */
    public PageReponse<ConversationResponse> listerConversations(String utilisateurId, int page, int taille) {
        exigerUtilisateur(utilisateurId);
        return PageReponse.depuis(
                conversationRepository.listerPourParticipant(utilisateurId, pagination(page, taille, TRI_CONVERSATIONS)),
                conversation -> ConversationResponse.depuis(conversation, utilisateurId));
    }

    /** @throws ConversationIntrouvableException conversation inexistante ou d'autrui (404) */
    public ConversationResponse consulterConversation(long id, String utilisateurId) {
        return ConversationResponse.depuis(conversationDe(id, utilisateurId), utilisateurId);
    }

    /**
     * Historique d'une conversation, dans l'ordre chronologique. Les nouveaux messages s'ajoutent
     * en fin d'historique : les pages deja lues ne changent pas.
     *
     * @throws ConversationIntrouvableException conversation inexistante ou d'autrui (404)
     */
    public PageReponse<MessageResponse> listerMessages(long id, String utilisateurId, int page, int taille) {
        Pageable pageable = pagination(page, taille, TRI_MESSAGES);
        Conversation conversation = conversationDe(id, utilisateurId);
        return PageReponse.depuis(messageRepository.findByConversationId(id, pageable),
                message -> MessageResponse.depuis(message, conversation, utilisateurId));
    }

    /**
     * Envoie un message dans une conversation de l'utilisateur.
     *
     * <p>La conversation est verrouillee : les envois simultanes sont enregistres l'un apres
     * l'autre, et la date d'un message n'est jamais anterieure a celle du precedent (meme avec
     * un leger decalage d'horloge entre instances).
     *
     * @throws MessageInvalideException         contenu refuse (400)
     * @throws ConversationIntrouvableException conversation inexistante ou d'autrui (404)
     * @throws ConversationFermeeException      annonce refusee par la moderation (409)
     */
    @Transactional
    public MessageResponse envoyerMessage(long id, String utilisateurId, String contenu) {
        exigerUtilisateur(utilisateurId);
        String texte = validateur.valider(contenu);
        Conversation conversation = conversationRepository.verrouillerPourParticipant(id, utilisateurId)
                .orElseThrow(() -> new ConversationIntrouvableException(id));
        if (!ConversationResponse.ecritureOuverte(conversation.getAnnonce())) {
            throw new ConversationFermeeException(id);
        }
        Instant maintenant = Instant.now(horloge);
        if (maintenant.isBefore(conversation.getMisAJourLe())) {
            maintenant = conversation.getMisAJourLe();
        }
        Message message = messageRepository.save(new Message(id, utilisateurId, texte, maintenant));
        conversation.marquerActivite(maintenant);
        return MessageResponse.depuis(message, conversation, utilisateurId);
    }

    private Conversation conversationDe(long id, String utilisateurId) {
        exigerUtilisateur(utilisateurId);
        return conversationRepository.trouverPourParticipant(id, utilisateurId)
                .orElseThrow(() -> new ConversationIntrouvableException(id));
    }

    /** Pagination bornee : jamais de liste illimitee. */
    static Pageable pagination(int page, int taille, Sort tri) {
        if (page < 0) {
            throw new PaginationInvalideException("Le numero de page doit etre positif ou nul.");
        }
        if (taille < 1 || taille > TAILLE_PAGE_MAX) {
            throw new PaginationInvalideException("La taille de page doit etre comprise entre 1 et " + TAILLE_PAGE_MAX + ".");
        }
        return PageRequest.of(page, taille, tri);
    }

    private static void exigerUtilisateur(String utilisateurId) {
        if (!StringUtils.hasText(utilisateurId)) {
            throw new IllegalArgumentException("Identifiant de l'utilisateur absent");
        }
    }
}
