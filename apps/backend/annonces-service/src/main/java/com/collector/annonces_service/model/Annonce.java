package com.collector.annonces_service.model;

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

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String titre;
    private String description;
    private BigDecimal prix;
    private String statut;

    public Annonce(Long id, String titre, String description,
                   BigDecimal prix, String statut) {
        this.id = id;
        this.titre = titre;
        this.description = description;
        this.prix = prix;
        this.statut = statut;
    }
}