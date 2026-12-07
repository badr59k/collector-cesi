package com.collector.annonces_service.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Conversation entre un acheteur et le vendeur d'une annonce (migration V4).
 *
 * <p>Les deux participants sont des identifiants Keycloak (claim "sub"). Ils sont fixes a la
 * creation et ne changent jamais : l'acheteur est l'auteur de la demande, le vendeur est copie
 * depuis l'annonce en base. La ligne est creee par une insertion SQL idempotente
 * (ConversationRepository#creerSiAbsente), jamais a partir d'une entite fournie par le client.
 */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "conversation")
public class Conversation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "annonce_id", nullable = false)
    private Annonce annonce;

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
