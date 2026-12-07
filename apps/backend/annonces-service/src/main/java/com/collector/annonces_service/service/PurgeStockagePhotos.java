package com.collector.annonces_service.service;

import com.collector.annonces_service.repository.ObjetsASupprimerRepository;
import com.collector.annonces_service.repository.TachePurge;
import com.collector.annonces_service.stockage.StockagePhotos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;

/**
 * Suppression des objets du bucket planifies dans objet_stockage_a_supprimer : photos supprimees,
 * photos des annonces supprimees (cascade + trigger) et depots interrompus.
 *
 * <p>Une suppression immediate est tentee apres chaque operation ; la purge periodique reprend
 * tout ce qui a echoue. Aucun appel au bucket n'a lieu dans une transaction PostgreSQL :
 * <ol>
 *   <li>transaction courte : prise d'un lot sous bail (SKIP LOCKED), validee avant de continuer ;</li>
 *   <li>hors transaction : suppression de chaque objet dans le bucket ;</li>
 *   <li>transaction courte par cle : confirmation (retrait de la file) ou report, seulement si la
 *       prise est toujours la derniere.</li>
 * </ol>
 * La suppression S3 est idempotente : si une instance depasse son bail ou s'arrete en cours de
 * route, la cle est reprise par une autre, et supprimer deux fois le meme objet est sans effet.
 * Une cle n'est retiree de la file qu'apres la suppression effective de son objet.
 */
@Component
public class PurgeStockagePhotos {

    /**
     * Cles prises a la fois. Avec le delai maximal d'un appel au stockage (60 s, voir
     * StockagePhotosConfig), un lot complet est traite en moins de 10 minutes.
     */
    static final int TAILLE_LOT = 10;

    /** Duree pendant laquelle une cle prise n'est proposee a aucune autre instance. */
    static final Duration BAIL = Duration.ofMinutes(15);

    private static final Logger LOG = LoggerFactory.getLogger(PurgeStockagePhotos.class);

    private final StockagePhotos stockage;
    private final ObjetsASupprimerRepository objetsASupprimer;
    private final PhotoAnnonceTransactions transactions;
    private final TransactionTemplate transactionTemplate;

    public PurgeStockagePhotos(StockagePhotos stockage, ObjetsASupprimerRepository objetsASupprimer,
                               PhotoAnnonceTransactions transactions, PlatformTransactionManager transactionManager) {
        this.stockage = stockage;
        this.objetsASupprimer = objetsASupprimer;
        this.transactions = transactions;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * Supprime un objet sans attendre la purge. Appelee hors transaction : suppression dans le
     * bucket, puis retrait de la cle dans une transaction courte. En cas d'echec, la cle reste
     * dans la file et sera reprise plus tard : l'appelant n'est jamais interrompu.
     */
    public void purgerMaintenant(String cle) {
        try {
            stockage.supprimer(cle);
            transactions.retirerDeLaFile(cle);
        } catch (RuntimeException e) {
            LOG.warn("Suppression de l'objet {} differee : {}", cle, e.getClass().getSimpleName());
        }
    }

    /**
     * Purge periodique des objets dont la suppression est due. Si PostgreSQL devient injoignable
     * en cours de lot, les cles restantes sont reprises a l'expiration de leur bail.
     */
    @Scheduled(fixedDelayString = "${collector.photos.purge.delai:PT1M}",
            initialDelayString = "${collector.photos.purge.delai:PT1M}")
    public void purgerFile() {
        if (!stockage.disponible()) {
            return;
        }
        List<TachePurge> lot = java.util.Objects.requireNonNull(
                transactionTemplate.execute(statut -> objetsASupprimer.prendreLot(TAILLE_LOT, BAIL)),
                "La prise du lot de purge ne doit pas retourner null");

        if (lot.isEmpty()) {
            return;
        }
        // La transaction de prise est validee : plus aucun verrou n'est tenu pendant les appels reseau.
        for (TachePurge tache : lot) {
            traiter(tache);
        }
    }

    private void traiter(TachePurge tache) {
        try {
            stockage.supprimer(tache.cle());
        } catch (RuntimeException e) {
            LOG.warn("Suppression de l'objet {} reportee : {}", tache.cle(), e.getClass().getSimpleName());
            transactionTemplate.executeWithoutResult(statut -> objetsASupprimer.reporter(tache));
            return;
        }
        Boolean retiree = transactionTemplate.execute(statut -> objetsASupprimer.confirmerSuppression(tache));
        if (!Boolean.TRUE.equals(retiree)) {
            // Bail depasse : une autre prise a eu lieu et confirmera elle-meme (suppression idempotente).
            LOG.info("Objet {} supprime apres expiration du bail", tache.cle());
        }
    }
}
