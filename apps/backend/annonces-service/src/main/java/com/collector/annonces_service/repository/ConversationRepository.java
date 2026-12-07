package com.collector.annonces_service.repository;

import com.collector.annonces_service.model.Conversation;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

/**
 * Acces aux conversations. Toute lecture filtre sur le participant (acheteur OU vendeur) :
 * une conversation d'autrui n'est jamais chargee, et se confond avec une conversation inexistante.
 */
public interface ConversationRepository extends JpaRepository<Conversation, Long> {

    /**
     * Cree la conversation si elle n'existe pas encore (INSERT ... ON CONFLICT DO NOTHING).
     *
     * <p>La contrainte UNIQUE (annonce_id, acheteur_id) arbitre les creations simultanees, sur
     * toutes les instances : une seule insertion aboutit, l'autre attend la fin de la premiere
     * transaction puis n'insere rien. Aucune violation de contrainte n'est levee, la transaction
     * reste utilisable pour relire la conversation existante.
     *
     * @return 1 si la conversation vient d'etre creee, 0 si elle existait deja
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = "INSERT INTO conversation (annonce_id, acheteur_id, vendeur_id, created_at, updated_at) "
            + "VALUES (:annonceId, :acheteurId, :vendeurId, :maintenant, :maintenant) "
            + "ON CONFLICT (annonce_id, acheteur_id) DO NOTHING")
    int creerSiAbsente(@Param("annonceId") Long annonceId, @Param("acheteurId") String acheteurId,
            @Param("vendeurId") String vendeurId, @Param("maintenant") Instant maintenant);

    /** Conversation d'un acheteur sur une annonce, avec son annonce. */
    @Query("SELECT c FROM Conversation c JOIN FETCH c.annonce"
            + " WHERE c.annonce.id = :annonceId AND c.acheteurId = :acheteurId")
    Optional<Conversation> trouverParAnnonceEtAcheteur(@Param("annonceId") Long annonceId,
            @Param("acheteurId") String acheteurId);

    /** Conversation dont l'utilisateur est participant, avec son annonce ; vide sinon. */
    @Query("SELECT c FROM Conversation c JOIN FETCH c.annonce"
            + " WHERE c.id = :id AND (c.acheteurId = :utilisateurId OR c.vendeurId = :utilisateurId)")
    Optional<Conversation> trouverPourParticipant(@Param("id") Long id, @Param("utilisateurId") String utilisateurId);

    /**
     * Conversation du participant, verrouillee jusqu'a la fin de la transaction. Seule la ligne
     * de la conversation est verrouillee (pas l'annonce) : les envois d'une meme conversation sont
     * traites l'un apres l'autre, ce qui garantit un ordre chronologique strict de ses messages.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Conversation c"
            + " WHERE c.id = :id AND (c.acheteurId = :utilisateurId OR c.vendeurId = :utilisateurId)")
    Optional<Conversation> verrouillerPourParticipant(@Param("id") Long id, @Param("utilisateurId") String utilisateurId);

    /** Conversations de l'utilisateur, acheteur ou vendeur, avec leur annonce ; tri par le Pageable. */
    @Query(value = "SELECT c FROM Conversation c JOIN FETCH c.annonce"
            + " WHERE c.acheteurId = :utilisateurId OR c.vendeurId = :utilisateurId",
            countQuery = "SELECT count(c) FROM Conversation c"
            + " WHERE c.acheteurId = :utilisateurId OR c.vendeurId = :utilisateurId")
    Page<Conversation> listerPourParticipant(@Param("utilisateurId") String utilisateurId, Pageable pageable);
}
