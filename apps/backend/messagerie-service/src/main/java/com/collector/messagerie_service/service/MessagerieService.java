package com.collector.messagerie_service.service;

import com.collector.messagerie_service.annonce.AnnonceContact;
import com.collector.messagerie_service.annonce.AnnoncesIndisponiblesException;
import com.collector.messagerie_service.annonce.ResolveurAnnonce;
import com.collector.messagerie_service.dto.ConversationResponse;
import com.collector.messagerie_service.dto.MessageResponse;
import com.collector.messagerie_service.dto.PageReponse;
import com.collector.messagerie_service.model.Conversation;
import com.collector.messagerie_service.repository.ConversationRepository;
import com.collector.messagerie_service.repository.MessageRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Messagerie entre un acheteur et le vendeur d'une annonce.
 *
 * <p>Identites : l'utilisateur est toujours le claim "sub" du JWT valide ; le vendeur d'une
 * conversation est celui qu'annonces-service donne pour l'annonce ({@link ResolveurAnnonce}).
 * Aucun identifiant de participant n'est lu dans la requete.
 *
 * <p>Acces : chaque lecture ou ecriture filtre sur le participant en base. Une conversation
 * d'autrui est traitee comme inexistante (404), quel que soit le role de l'appelant.
 *
 * <p>Annonce : verifiee aupres d'annonces-service a l'ouverture et a chaque envoi, hors de toute
 * transaction (NOT_SUPPORTED : aucune connexion ni verrou tenus pendant l'appel HTTP), puis la
 * conversation ou le message sont enregistres dans une transaction courte. Si annonces-service ne repond pas de facon fiable, l'operation est refusee (503) ;
 * la lecture de l'historique, purement locale, reste possible. Politique de la V1 :
 * <ul>
 *   <li>ouverture : seulement sur une annonce PUBLIEE avec un vendeur connu, jamais sur la sienne ;</li>
 *   <li>annonce repassee EN_ATTENTE : la conversation reste ouverte ;</li>
 *   <li>annonce REFUSEE ou supprimee : conversation en lecture seule (409 a l'envoi). Elle n'est
 *       pas supprimee : aucune synchronisation ne previent encore la messagerie d'une suppression.</li>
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

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final MessagerieTransactions transactions;
    private final ResolveurAnnonce resolveurAnnonce;
    private final ValidateurMessage validateur;
    private final Clock horloge;

    @Autowired
    public MessagerieService(ConversationRepository conversationRepository, MessageRepository messageRepository,
                             MessagerieTransactions transactions, ResolveurAnnonce resolveurAnnonce,
                             ValidateurMessage validateur) {
        this(conversationRepository, messageRepository, transactions, resolveurAnnonce, validateur, Clock.systemUTC());
    }

    MessagerieService(ConversationRepository conversationRepository, MessageRepository messageRepository,
                      MessagerieTransactions transactions, ResolveurAnnonce resolveurAnnonce,
                      ValidateurMessage validateur, Clock horloge) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.transactions = transactions;
        this.resolveurAnnonce = resolveurAnnonce;
        this.validateur = validateur;
        this.horloge = horloge;
    }

    /**
     * Ouvre la conversation de l'acheteur sur une annonce, ou retrouve celle qui existe deja.
     *
     * @throws AnnonceIntrouvableException      annonce inexistante ou non publiee (404)
     * @throws ConversationImpossibleException  annonce sans vendeur connu (409)
     * @throws ContactInterditException         l'acheteur est le vendeur de l'annonce (403)
     * @throws AnnoncesIndisponiblesException   annonces-service ne peut pas confirmer l'annonce (503)
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public OuvertureConversation ouvrirConversation(long annonceId, String acheteurId) {
        exigerUtilisateur(acheteurId);
        AnnonceContact annonce = resolveurAnnonce.resoudre(annonceId)
                .filter(AnnonceContact::publiee)
                .orElseThrow(() -> new AnnonceIntrouvableException(annonceId));
        if (!annonce.vendeurConnu()) {
            throw new ConversationImpossibleException(annonceId);
        }
        if (annonce.vendeurId().equals(acheteurId)) {
            throw new ContactInterditException(annonceId);
        }
        return transactions.ouvrir(annonceId, acheteurId, annonce.vendeurId(), Instant.now(horloge));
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
     * en fin d'historique : les pages deja lues ne changent pas. Aucun appel a annonces-service.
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
     * Envoie un message dans une conversation de l'utilisateur. L'annonce est verifiee aupres
     * d'annonces-service avant l'enregistrement, hors transaction.
     *
     * @throws MessageInvalideException         contenu refuse (400)
     * @throws ConversationIntrouvableException conversation inexistante ou d'autrui (404)
     * @throws ConversationFermeeException      annonce refusee ou supprimee (409)
     * @throws AnnoncesIndisponiblesException   annonces-service ne peut pas confirmer l'annonce (503)
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public MessageResponse envoyerMessage(long id, String utilisateurId, String contenu) {
        exigerUtilisateur(utilisateurId);
        String texte = validateur.valider(contenu);
        Conversation conversation = conversationDe(id, utilisateurId);
        Optional<AnnonceContact> annonce = resolveurAnnonce.resoudre(conversation.getAnnonceId());
        // Annonce supprimee, refusee, ou dont le vendeur ne correspond plus : plus aucun envoi.
        boolean ouverte = annonce.filter(AnnonceContact::ecritureOuverte)
                .filter(contact -> conversation.getVendeurId().equals(contact.vendeurId()))
                .isPresent();
        if (!ouverte) {
            throw new ConversationFermeeException(id);
        }
        return transactions.enregistrerMessage(id, utilisateurId, texte, Instant.now(horloge));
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
