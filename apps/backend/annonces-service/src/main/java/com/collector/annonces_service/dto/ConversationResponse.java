package com.collector.annonces_service.dto;

import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.model.Conversation;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Conversation telle que vue par l'un de ses participants. Aucun identifiant Keycloak n'est
 * expose : seul le role du lecteur (ACHETEUR ou VENDEUR) est indique.
 *
 * @param monRole         role du lecteur dans la conversation
 * @param ecritureOuverte faux si l'annonce a ete refusee : la conversation est alors en lecture seule
 */
public record ConversationResponse(Long id, AnnonceResume annonce, String monRole, boolean ecritureOuverte,
                                   Instant creeeLe, Instant misAJourLe) {

    public static final String ACHETEUR = "ACHETEUR";
    public static final String VENDEUR = "VENDEUR";

    /**
     * Annonce de la conversation. Titre et prix ne sont donnes a l'acheteur que si l'annonce est
     * publiee : une annonce en attente ou refusee n'est jamais divulguee par la messagerie. Le
     * vendeur voit toujours sa propre annonce.
     */
    public record AnnonceResume(Long id, boolean enLigne, String titre, BigDecimal prix) {
    }

    /** @param lecteurId claim "sub" du lecteur, participant de la conversation */
    public static ConversationResponse depuis(Conversation conversation, String lecteurId) {
        Annonce annonce = conversation.getAnnonce();
        boolean vendeur = lecteurId.equals(conversation.getVendeurId());
        boolean enLigne = Annonce.STATUT_PUBLIEE.equals(annonce.getStatut());
        AnnonceResume resume = enLigne || vendeur
                ? new AnnonceResume(annonce.getId(), enLigne, annonce.getTitre(), annonce.getPrix())
                : new AnnonceResume(annonce.getId(), false, null, null);
        return new ConversationResponse(conversation.getId(), resume, vendeur ? VENDEUR : ACHETEUR,
                ecritureOuverte(annonce), conversation.getCreeeLe(), conversation.getMisAJourLe());
    }

    /** Politique de la V1 : seule une annonce refusee ferme la conversation a l'ecriture. */
    public static boolean ecritureOuverte(Annonce annonce) {
        return !Annonce.STATUT_REFUSEE.equals(annonce.getStatut());
    }
}
