package com.collector.annonces_service.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Photo d'une annonce : metadonnees en base, contenu dans le bucket prive. La cle de l'objet
 * reste interne au serveur. Les photos ne sont jamais modifiees : seulement ajoutees ou supprimees.
 */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "photo_annonce")
public class PhotoAnnonce {

    /** Nombre maximal de photos par annonce, garanti par la base (ordre de 1 a 5, unique). */
    public static final int MAXIMUM_PAR_ANNONCE = 5;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "annonce_id", nullable = false)
    private Long annonceId;

    @Column(name = "cle_objet", nullable = false, unique = true, length = 200)
    private String cleObjet;

    @Column(name = "type_mime", nullable = false, length = 20)
    private String typeMime;

    @Column(nullable = false)
    private int taille;

    @Column(nullable = false)
    private int largeur;

    @Column(nullable = false)
    private int hauteur;

    @Column(nullable = false)
    private short ordre;

    public PhotoAnnonce(Long annonceId, String cleObjet, String typeMime, int taille,
                        int largeur, int hauteur, short ordre) {
        this.annonceId = annonceId;
        this.cleObjet = cleObjet;
        this.typeMime = typeMime;
        this.taille = taille;
        this.largeur = largeur;
        this.hauteur = hauteur;
        this.ordre = ordre;
    }
}
