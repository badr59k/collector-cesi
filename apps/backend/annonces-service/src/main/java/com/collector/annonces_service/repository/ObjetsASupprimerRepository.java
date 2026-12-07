package com.collector.annonces_service.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.List;

/**
 * File des objets du bucket a supprimer (table objet_stockage_a_supprimer, migration V3).
 *
 * <p>Alimentee par le trigger de suppression des photos, et par les reservations de depot :
 * une cle est reservee AVANT l'envoi au stockage et liberee dans la transaction qui enregistre
 * la photo. Un depot interrompu (erreur, arret du Pod) laisse sa reservation, et l'objet est
 * purge a son expiration : aucun objet ne reste orphelin.
 *
 * <p>Les methodes doivent etre appelees dans une transaction courte : aucune ne fait d'appel
 * reseau, et la purge supprime les objets du bucket entre deux transactions (voir
 * PurgeStockagePhotos).
 */
@Repository
public class ObjetsASupprimerRepository {

    @PersistenceContext
    private EntityManager entityManager;

    /** Reserve une cle : purge possible seulement apres le delai, si le depot n'a pas abouti. */
    public void reserver(String cle, Duration delai) {
        entityManager.createNativeQuery("INSERT INTO objet_stockage_a_supprimer (cle_objet, purger_apres) "
                        + "VALUES (:cle, now() + make_interval(secs => :secondes))")
                .setParameter("cle", cle)
                .setParameter("secondes", (double) delai.toSeconds())
                .executeUpdate();
    }

    /** Retire une cle de la file apres la suppression immediate de son objet (objet absent du bucket). */
    public void retirer(String cle) {
        entityManager.createNativeQuery("DELETE FROM objet_stockage_a_supprimer WHERE cle_objet = :cle")
                .setParameter("cle", cle)
                .executeUpdate();
    }

    /** Rend une cle purgeable immediatement (compensation d'un depot non enregistre). */
    public void planifierMaintenant(String cle) {
        entityManager.createNativeQuery("INSERT INTO objet_stockage_a_supprimer (cle_objet, purger_apres) "
                        + "VALUES (:cle, now()) ON CONFLICT (cle_objet) DO UPDATE SET purger_apres = now()")
                .setParameter("cle", cle)
                .executeUpdate();
    }

    /**
     * Leve la reservation d'un depot, dans la transaction qui enregistre la photo. Refuse si la
     * purge a deja pris la cle (reservation expiree) : l'objet est peut-etre deja supprime.
     *
     * @return true si la reservation etait intacte et a ete levee
     */
    public boolean leverReservation(String cle) {
        return entityManager.createNativeQuery("DELETE FROM objet_stockage_a_supprimer "
                        + "WHERE cle_objet = :cle AND tentatives = 0")
                .setParameter("cle", cle)
                .executeUpdate() == 1;
    }

    /**
     * Prend les prochaines cles purgeables pour cette instance, sous bail. A appeler dans une
     * transaction courte, validee AVANT toute suppression dans le bucket :
     * <ul>
     *   <li>FOR UPDATE SKIP LOCKED : deux instances qui prennent un lot en meme temps obtiennent
     *       des cles differentes, sans s'attendre ;</li>
     *   <li>le bail (purger_apres repousse) rend les cles invisibles aux autres instances apres la
     *       validation, pendant les appels reseau ;</li>
     *   <li>si l'instance s'arrete, les cles redeviennent purgeables a l'expiration du bail ;</li>
     *   <li>le numero de prise (tentatives + 1) sert de jeton pour confirmer ou reporter.</li>
     * </ul>
     */
    @SuppressWarnings("unchecked")
    public List<TachePurge> prendreLot(int taille, Duration bail) {
        List<Object[]> lignes = entityManager.createNativeQuery("SELECT cle_objet, tentatives "
                        + "FROM objet_stockage_a_supprimer WHERE purger_apres <= now() "
                        + "ORDER BY purger_apres LIMIT :taille FOR UPDATE SKIP LOCKED")
                .setParameter("taille", taille)
                .getResultList();
        if (lignes.isEmpty()) {
            return List.of();
        }
        List<TachePurge> lot = lignes.stream()
                .map(ligne -> new TachePurge((String) ligne[0], ((Number) ligne[1]).intValue() + 1))
                .toList();
        // Lignes deja verrouillees par cette transaction : la mise a jour ne peut pas etre devancee.
        entityManager.createNativeQuery("UPDATE objet_stockage_a_supprimer SET tentatives = tentatives + 1, "
                        + "purger_apres = now() + make_interval(secs => :secondes) WHERE cle_objet IN (:cles)")
                .setParameter("secondes", (double) bail.toSeconds())
                .setParameter("cles", lot.stream().map(TachePurge::cle).toList())
                .executeUpdate();
        return lot;
    }

    /**
     * Objet supprime du bucket : retire la cle, seulement si cette prise est toujours la derniere.
     * Une instance plus lente que son bail ne touche pas a la prise suivante.
     *
     * @return true si la cle a ete retiree
     */
    public boolean confirmerSuppression(TachePurge tache) {
        return entityManager.createNativeQuery("DELETE FROM objet_stockage_a_supprimer "
                        + "WHERE cle_objet = :cle AND tentatives = :prise")
                .setParameter("cle", tache.cle())
                .setParameter("prise", tache.prise())
                .executeUpdate() == 1;
    }

    /**
     * Echec de suppression : la cle reste dans la file et sera reprise plus tard, avec un delai
     * croissant (5 minutes par prise, au plus 1 heure). Sans effet si une autre prise a eu lieu.
     *
     * @return true si la cle a ete reportee
     */
    public boolean reporter(TachePurge tache) {
        return entityManager.createNativeQuery("UPDATE objet_stockage_a_supprimer "
                        + "SET purger_apres = now() + make_interval(mins => LEAST(60, tentatives * 5)) "
                        + "WHERE cle_objet = :cle AND tentatives = :prise")
                .setParameter("cle", tache.cle())
                .setParameter("prise", tache.prise())
                .executeUpdate() == 1;
    }
}
