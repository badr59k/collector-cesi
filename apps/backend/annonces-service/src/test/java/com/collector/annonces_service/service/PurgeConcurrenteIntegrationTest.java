package com.collector.annonces_service.service;

import com.collector.annonces_service.PhotosIntegrationBase;
import com.collector.annonces_service.image.ImagesDeTest;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.repository.ObjetsASupprimerRepository;
import com.collector.annonces_service.repository.TachePurge;
import com.collector.annonces_service.stockage.StockageIndisponibleException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Purge de la file des objets a supprimer sur PostgreSQL 17 reel : deux instances simultanees,
 * arret d'une instance apres la prise d'un lot, instance plus lente que son bail, panne du
 * stockage et depot plus long que sa reservation.
 */
class PurgeConcurrenteIntegrationTest extends PhotosIntegrationBase {

    private static final long DELAI_SECONDES = 30;

    @Autowired
    private PurgeStockagePhotos purge;

    @Autowired
    private ObjetsASupprimerRepository objetsASupprimer;

    @Autowired
    private PhotoAnnonceService photoService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @PersistenceContext
    private EntityManager entityManager;

    private final ExecutorService executeur = Executors.newFixedThreadPool(2);

    @AfterEach
    void arreter() {
        executeur.shutdownNow();
    }

    private TransactionTemplate transaction() {
        return new TransactionTemplate(transactionManager);
    }

    /** Depose un objet et planifie sa suppression immediate, comme apres une suppression de photo. */
    private String objetAPurger(long annonceId, String nom) {
        String cle = prefixe(annonceId) + nom;
        stockage.ajouter(cle);
        transaction().executeWithoutResult(statut -> objetsASupprimer.planifierMaintenant(cle));
        return cle;
    }

    /** Prise d'un lot par une instance, dans sa propre transaction validee. */
    private TachePurge prendre(String cle) {
        List<TachePurge> lot = transaction().execute(statut ->
                objetsASupprimer.prendreLot(PurgeStockagePhotos.TAILLE_LOT, PurgeStockagePhotos.BAIL));
        return lot.stream().filter(tache -> tache.cle().equals(cle)).findFirst().orElseThrow();
    }

    /** Simule l'expiration du bail ou de la reservation de la cle. */
    private void expirer(String cle) {
        transaction().executeWithoutResult(statut -> entityManager
                .createNativeQuery("UPDATE objet_stockage_a_supprimer SET purger_apres = now() - interval '1 second' "
                        + "WHERE cle_objet = :cle")
                .setParameter("cle", cle)
                .executeUpdate());
    }

    /** Numero de prise et purge planifiee dans plus de 4 minutes (bail ou report en cours). */
    private Object[] etat(String cle) {
        return transaction().execute(statut -> (Object[]) entityManager
                .createNativeQuery("SELECT tentatives, purger_apres > now() + interval '4 minutes' "
                        + "FROM objet_stockage_a_supprimer WHERE cle_objet = :cle")
                .setParameter("cle", cle)
                .getSingleResult());
    }

    /**
     * Vrai si la ligne de la cle peut etre verrouillee immediatement par une autre transaction,
     * c'est-a-dire si aucune transaction ne la tient.
     */
    private boolean ligneLibre(String cle) {
        TransactionTemplate autre = transaction();
        autre.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            autre.executeWithoutResult(statut -> entityManager
                    .createNativeQuery("SELECT cle_objet FROM objet_stockage_a_supprimer WHERE cle_objet = :cle "
                            + "FOR UPDATE NOWAIT")
                    .setParameter("cle", cle)
                    .getResultList());
            return true;
        } catch (RuntimeException verrouillee) {
            return false;
        }
    }

    @Test
    void deuxInstancesSePartagentLaFileSansDoublonNiTransactionOuverte() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        List<String> cles = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            cles.add(objetAPurger(id, "objet-" + i + ".png"));
        }
        CountDownLatch rendezVous = new CountDownLatch(2);
        List<Boolean> simultanees = Collections.synchronizedList(new ArrayList<>());
        List<Boolean> transactionsActives = Collections.synchronizedList(new ArrayList<>());
        List<Boolean> lignesLibres = Collections.synchronizedList(new ArrayList<>());
        Set<String> instances = ConcurrentHashMap.newKeySet();
        stockage.avantSuppression(cle -> {
            if (!cle.startsWith(prefixe(id))) {
                return;
            }
            boolean premiereSuppression = instances.add(Thread.currentThread().getName());
            transactionsActives.add(TransactionSynchronizationManager.isActualTransactionActive());
            lignesLibres.add(ligneLibre(cle));
            if (premiereSuppression) {
                // Chaque instance attend l'autre au milieu de son premier lot : les deux lots sont
                // pris et traites en meme temps.
                rendezVous.countDown();
                try {
                    simultanees.add(rendezVous.await(DELAI_SECONDES, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    simultanees.add(false);
                }
            }
        });

        List<Future<?>> replicas = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            replicas.add(executeur.submit(() -> {
                for (int tour = 0; tour < 5 && !fileDeSuppression(id).isEmpty(); tour++) {
                    purge.purgerFile();
                }
            }));
        }
        for (Future<?> replica : replicas) {
            replica.get(DELAI_SECONDES * 2, TimeUnit.SECONDS);
        }

        assertThat(simultanees).containsExactly(true, true);
        assertThat(instances).hasSize(2);
        // Chaque objet est supprime une seule fois, et la file est videe.
        for (String cle : cles) {
            assertThat(stockage.suppressions(cle)).as(cle).isEqualTo(1);
        }
        assertThat(objets(id)).isEmpty();
        assertThat(fileDeSuppression(id)).isEmpty();
        // Pendant chaque appel au stockage : aucune transaction dans le thread, aucune ligne verrouillee.
        assertThat(transactionsActives).hasSize(25).containsOnly(false);
        assertThat(lignesLibres).hasSize(25).containsOnly(true);
    }

    @Test
    void cleRepriseApresLArretDUneInstanceEnCoursDeLot() {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        String cle = objetAPurger(id, "arret.png");

        // Une instance prend la cle puis s'arrete avant de la supprimer.
        TachePurge priseInterrompue = prendre(cle);
        assertThat(priseInterrompue.prise()).isEqualTo(1);

        // Pendant le bail, aucune autre instance ne la traite, et elle n'est pas perdue.
        purge.purgerFile();
        assertThat(stockage.suppressions(cle)).isZero();
        assertThat(fileDeSuppression(id)).containsExactly(cle);
        assertThat(etat(cle)).containsExactly(1, true);

        // A l'expiration du bail, la cle est reprise et l'objet supprime.
        expirer(cle);
        purge.purgerFile();

        assertThat(stockage.suppressions(cle)).isEqualTo(1);
        assertThat(objets(id)).isEmpty();
        assertThat(fileDeSuppression(id)).isEmpty();
    }

    @Test
    void instanceEnRetardSurSonBailNeTouchePasALaPriseSuivante() {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        String cle = objetAPurger(id, "retard.png");
        TachePurge lente = prendre(cle);
        expirer(cle);
        TachePurge suivante = prendre(cle);
        assertThat(suivante.prise()).isEqualTo(lente.prise() + 1);

        // L'instance lente ne peut ni reporter ni retirer la cle reprise par une autre.
        assertThat(Boolean.TRUE.equals(
                transaction().execute(statut -> objetsASupprimer.reporter(lente)))).isFalse();

        assertThat(Boolean.TRUE.equals(
                transaction().execute(statut -> objetsASupprimer.confirmerSuppression(lente)))).isFalse();

        assertThat(etat(cle)).containsExactly(2, true);

        assertThat(Boolean.TRUE.equals(
                transaction().execute(statut -> objetsASupprimer.confirmerSuppression(suivante)))).isTrue();
        assertThat(fileDeSuppression(id)).isEmpty();
    }

    @Test
    void panneDuStockagePendantLaPurgeNePerdAucuneCle() {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        String cle = objetAPurger(id, "panne.png");
        stockage.echecSuppression(true);

        purge.purgerFile();

        // Cle reportee de 5 minutes, objet toujours present.
        assertThat(fileDeSuppression(id)).containsExactly(cle);
        assertThat(etat(cle)).containsExactly(1, true);
        assertThat(objets(id)).containsExactly(cle);

        // Avant l'echeance, la cle n'est pas reprise.
        stockage.echecSuppression(false);
        purge.purgerFile();
        assertThat(stockage.suppressions(cle)).isEqualTo(1);

        expirer(cle);
        purge.purgerFile();

        assertThat(stockage.suppressions(cle)).isEqualTo(2);
        assertThat(objets(id)).isEmpty();
        assertThat(fileDeSuppression(id)).isEmpty();
    }

    @Test
    void depotPlusLongQueSaReservationRefuseSansPhotoSansObjet() {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        // Le depot dure plus que la reservation : la purge prend la cle et supprime l'objet
        // avant l'enregistrement de la photo.
        stockage.apresDepot(cle -> {
            expirer(cle);
            purge.purgerFile();
        });

        assertThatThrownBy(() -> photoService.ajouterPhoto(id, ImagesDeTest.png(8, 8), "image/png", VENDEUR))
                .isInstanceOf(StockageIndisponibleException.class);

        // Aucune photo ne pointe vers un objet supprime ; rien ne reste dans le bucket ni dans la file.
        assertThat(photosEnBase(id)).isZero();
        assertThat(objets(id)).isEmpty();
        assertThat(fileDeSuppression(id)).isEmpty();
    }
}
