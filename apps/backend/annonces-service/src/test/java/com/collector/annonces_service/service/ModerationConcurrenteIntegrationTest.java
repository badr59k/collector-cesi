package com.collector.annonces_service.service;

import com.collector.annonces_service.PostgresDeTest;
import com.collector.annonces_service.dto.AnnonceResponse;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Decisions de moderation concurrentes sur PostgreSQL 17 (Testcontainers), dans de vraies
 * transactions separees (pas de transaction de test englobante).
 *
 * <p>Les annonces creees ici sont validees en base : chacune est supprimee apres le test, et
 * aucune autre ligne n'est touchee.
 */
@SpringBootTest
@Import(PostgresDeTest.class)
class ModerationConcurrenteIntegrationTest {

    private static final String PREMIER_ADMIN = "a0000000-0000-4000-8000-000000000001";
    private static final String SECOND_ADMIN = "a0000000-0000-4000-8000-000000000002";
    private static final long DELAI_SECONDES = 10;

    @Autowired
    private ModerationAnnonceService moderationAnnonceService;

    @Autowired
    private AnnonceRepository annonceRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final List<Long> annoncesCreees = new ArrayList<>();
    private final ExecutorService executeur = Executors.newFixedThreadPool(2);

    @AfterEach
    void nettoyer() {
        executeur.shutdownNow();
        annoncesCreees.forEach(annonceRepository::deleteById);
    }

    @Test
    void decisionConcurrenteAttendLaPremiereTransactionPuisEchoueEn409() throws Exception {
        long id = creerAnnonceEnAttente();
        CountDownLatch approbationFaite = new CountDownLatch(1);
        CountDownLatch validerApprobation = new CountDownLatch(1);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        // 1re transaction : approuve puis reste ouverte (verrou de ligne PostgreSQL conserve).
        Future<AnnonceResponse> approbation = executeur.submit(() -> transaction.execute(etat -> {
            AnnonceResponse resultat = moderationAnnonceService.approuver(id, PREMIER_ADMIN);
            approbationFaite.countDown();
            attendre(validerApprobation);
            return resultat;
        }));
        assertThat(approbationFaite.await(DELAI_SECONDES, TimeUnit.SECONDS)).isTrue();

        // 2e transaction : refus contradictoire, bloque tant que la premiere n'est pas validee.
        Future<AnnonceResponse> refus = executeur.submit(() -> moderationAnnonceService.refuser(id, SECOND_ADMIN));
        assertThatThrownBy(() -> refus.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

        validerApprobation.countDown();
        assertThat(approbation.get(DELAI_SECONDES, TimeUnit.SECONDS).statut()).isEqualTo(Annonce.STATUT_PUBLIEE);
        // Une fois debloque, le refus voit l'annonce PUBLIEE : aucune ligne modifiee, 409.
        assertThatThrownBy(() -> refus.get(DELAI_SECONDES, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(TransitionStatutInterditeException.class);
        assertThat(statutEnBase(id)).isEqualTo(Annonce.STATUT_PUBLIEE);
    }

    @Test
    void decisionsContradictoiresSimultaneesUneSeuleReussit() throws Exception {
        for (int tour = 0; tour < 20; tour++) {
            long id = creerAnnonceEnAttente();
            CyclicBarrier depart = new CyclicBarrier(2);

            Future<AnnonceResponse> approbation = executeur.submit(
                    simultanement(depart, () -> moderationAnnonceService.approuver(id, PREMIER_ADMIN)));
            Future<AnnonceResponse> refus = executeur.submit(
                    simultanement(depart, () -> moderationAnnonceService.refuser(id, SECOND_ADMIN)));

            List<AnnonceResponse> reussites = new ArrayList<>();
            for (Future<AnnonceResponse> decision : List.of(approbation, refus)) {
                try {
                    reussites.add(decision.get(DELAI_SECONDES, TimeUnit.SECONDS));
                } catch (ExecutionException echec) {
                    assertThat(echec.getCause()).isInstanceOf(TransitionStatutInterditeException.class);
                }
            }

            // Exactement une decision appliquee, et c'est elle qui est en base.
            assertThat(reussites).hasSize(1);
            assertThat(statutEnBase(id)).isEqualTo(reussites.get(0).statut());
        }
    }

    @Test
    void doubleApprobationSimultaneeUneSeuleReussit() throws Exception {
        long id = creerAnnonceEnAttente();
        CyclicBarrier depart = new CyclicBarrier(2);

        Future<AnnonceResponse> premiere = executeur.submit(
                simultanement(depart, () -> moderationAnnonceService.approuver(id, PREMIER_ADMIN)));
        Future<AnnonceResponse> seconde = executeur.submit(
                simultanement(depart, () -> moderationAnnonceService.approuver(id, SECOND_ADMIN)));

        int reussites = 0;
        for (Future<AnnonceResponse> decision : List.of(premiere, seconde)) {
            try {
                decision.get(DELAI_SECONDES, TimeUnit.SECONDS);
                reussites++;
            } catch (ExecutionException echec) {
                assertThat(echec.getCause()).isInstanceOf(TransitionStatutInterditeException.class);
            }
        }

        assertThat(reussites).isEqualTo(1);
        assertThat(statutEnBase(id)).isEqualTo(Annonce.STATUT_PUBLIEE);
    }

    private long creerAnnonceEnAttente() {
        Annonce annonce = new Annonce(null, "Game Boy DMG-01", "Console de 1989",
                new BigDecimal("140.00"), Annonce.STATUT_EN_ATTENTE);
        annonce.setVendeurId("6f1c2d3e-0000-4000-8000-00000000abcd");
        long id = annonceRepository.save(annonce).getId();
        annoncesCreees.add(id);
        return id;
    }

    private String statutEnBase(long id) {
        return annonceRepository.findById(id).orElseThrow().getStatut();
    }

    private static <T> Callable<T> simultanement(CyclicBarrier depart, Callable<T> decision) {
        return () -> {
            depart.await(DELAI_SECONDES, TimeUnit.SECONDS);
            return decision.call();
        };
    }

    private static void attendre(CountDownLatch signal) {
        try {
            if (!signal.await(DELAI_SECONDES, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Signal de test non recu");
            }
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interruption);
        }
    }
}
