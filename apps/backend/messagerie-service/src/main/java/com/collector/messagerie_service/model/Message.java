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
 * Message d'une conversation, en texte brut (jamais interprete comme du HTML). Un message
 * n'est ni modifie ni supprime individuellement : il disparait seulement avec sa conversation.
 */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "message")
public class Message {

    /** Longueur maximale d'un message, en caracteres (garantie aussi par la colonne VARCHAR(2000)). */
    public static final int LONGUEUR_MAX = 2000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "conversation_id", nullable = false)
    private Long conversationId;

    @Column(name = "expediteur_id", nullable = false)
    private String expediteurId;

    @Column(nullable = false, length = LONGUEUR_MAX)
    private String contenu;

    @Column(name = "created_at", nullable = false)
    private Instant creeLe;

    public Message(Long conversationId, String expediteurId, String contenu, Instant creeLe) {
        this.conversationId = conversationId;
        this.expediteurId = expediteurId;
        this.contenu = contenu;
        this.creeLe = creeLe;
    }
}
