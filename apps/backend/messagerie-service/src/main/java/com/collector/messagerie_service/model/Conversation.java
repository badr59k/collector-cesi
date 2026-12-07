package com.collector.messagerie_service.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Conversation entre un acheteur et le vendeur d'une annonce (migration V1).
 *
 * <p>L'annonce appartient a annonces-service : {@code annonceId} est une reference logique, sans
 * cle etrangere. Les deux participants sont des identifiants Keycloak (claim "sub") fixes a la
 * creation : l'acheteur est l'auteur de la demande, le vendeur est donne par annonces-service.
 * La ligne est creee par une insertion SQL idempotente (ConversationRepository#creerSiAbsente).
 */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "conversation")
public class Conversation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "annonce_id", nullable = false)
    private Long annonceId;

    @Column(name = "acheteur_id", nullable = false)
    private String acheteurId;

    @Column(name = "vendeur_id", nullable = false)
    private String vendeurId;

    @Column(name = "created_at", nullable = false)
    private Instant creeeLe;

    @Column(name = "updated_at", nullable = false)
    private Instant misAJourLe;

    /** Derniere activite (nouveau message) : sert au tri des conversations. */
    public void marquerActivite(Instant instant) {
        this.misAJourLe = instant;
    }
}
