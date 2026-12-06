package com.collector.annonces_service.repository;

import com.collector.annonces_service.model.Annonce;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** Acces aux annonces stockees dans PostgreSQL. */
public interface AnnonceRepository extends JpaRepository<Annonce, Long> {

    /** Annonces d'un statut donne, filtrees et triees par PostgreSQL (WHERE statut = ? ORDER BY id). */
    List<Annonce> findByStatutOrderByIdAsc(String statut);

    /** Annonce d'identifiant et de statut donnes ; vide si l'un des deux ne correspond pas. */
    Optional<Annonce> findByIdAndStatut(Long id, String statut);

    /**
     * Annonce d'identifiant donne appartenant a ce vendeur (WHERE id = ? AND vendeur_id = ?).
     * Vide si l'annonce n'existe pas, appartient a un autre vendeur ou n'a pas de proprietaire
     * (annonce historique, vendeur_id NULL : ne correspond a aucun vendeur).
     */
    Optional<Annonce> findByIdAndVendeurId(Long id, String vendeurId);
}
