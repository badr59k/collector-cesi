package com.collector.annonces_service.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "annonce")
public class Annonce {

    /** Seul statut visible du public : les annonces en attente ou refusees restent privees. */
    public static final String STATUT_PUBLIEE = "PUBLIEE";

    /** Statut impose a toute nouvelle annonce, en attente de moderation. */
    public static final String STATUT_EN_ATTENTE = "EN_ATTENTE";

    /** Annonce refusee par un administrateur : definitivement invisible du public. */
    public static final String STATUT_REFUSEE = "REFUSEE";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String titre;
    private String description;
    private BigDecimal prix;
    private String statut;

    /**
     * Identifiant Keycloak du vendeur (claim "sub"), impose par le serveur a la creation.
     * NULL pour les annonces historiques anterieures a la migration V2 : proprietaire inconnu.
     */
    @Column(name = "vendeur_id")
    private String vendeurId;

    public Annonce(Long id, String titre, String description,
                   BigDecimal prix, String statut) {
        this.id = id;
        this.titre = titre;
        this.description = description;
        this.prix = prix;
        this.statut = statut;
    }
}