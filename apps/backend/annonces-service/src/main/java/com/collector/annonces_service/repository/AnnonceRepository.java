package com.collector.annonces_service.repository;

import com.collector.annonces_service.model.Annonce;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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

    /**
     * Toutes les annonces d'un vendeur, quel que soit leur statut, les plus recentes d'abord
     * (WHERE vendeur_id = ? ORDER BY id DESC).
     *
     * <p>Ne jamais appeler avec null : Spring Data traduirait la condition en
     * "vendeur_id IS NULL" et renverrait les annonces historiques sans proprietaire.
     * AnnonceService refuse un identifiant vide avant tout appel.
     */
    List<Annonce> findByVendeurIdOrderByIdDesc(String vendeurId);

    /**
     * Annonce du vendeur, verrouillee jusqu'a la fin de la transaction (SELECT ... FOR UPDATE).
     * Serialise les ajouts et suppressions de photos d'une meme annonce entre toutes les
     * instances du backend, ainsi qu'avec les decisions de moderation.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Annonce a WHERE a.id = :id AND a.vendeurId = :vendeurId")
    Optional<Annonce> verrouillerAnnonceDuVendeur(@Param("id") Long id, @Param("vendeurId") String vendeurId);

    /**
     * Annonce d'identifiant et de statut donnes, verrouillee en lecture jusqu'a la fin de la
     * transaction (SELECT ... FOR SHARE). Utilisee a l'ouverture d'une conversation : l'annonce ne
     * peut ni etre supprimee ni changer de statut avant l'insertion de la conversation. Apres une
     * attente, PostgreSQL reevalue la condition de statut sur la valeur validee.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT a FROM Annonce a WHERE a.id = :id AND a.statut = :statut")
    Optional<Annonce> verrouillerEnLecture(@Param("id") Long id, @Param("statut") String statut);

    /**
     * Decision de moderation atomique : un seul UPDATE conditionnel, sans lecture prealable.
     * La ligne n'est modifiee que si elle est encore dans le statut attendu et n'appartient pas
     * au moderateur (une annonce historique sans vendeur reste moderable).
     *
     * <p>PostgreSQL verrouille la ligne pendant l'UPDATE : une decision concurrente attend la fin
     * de la premiere transaction, reevalue la condition sur la valeur validee et ne modifie alors
     * plus rien. Deux decisions contradictoires ne peuvent donc pas reussir toutes les deux.
     *
     * @return 1 si la transition a eu lieu, 0 sinon (annonce absente, deja moderee ou du moderateur)
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Annonce a SET a.statut = :nouveauStatut"
            + " WHERE a.id = :id AND a.statut = :statutAttendu"
            + " AND (a.vendeurId IS NULL OR a.vendeurId <> :moderateurId)")
    int changerStatutSiModerable(@Param("id") Long id, @Param("statutAttendu") String statutAttendu,
            @Param("nouveauStatut") String nouveauStatut, @Param("moderateurId") String moderateurId);
}
