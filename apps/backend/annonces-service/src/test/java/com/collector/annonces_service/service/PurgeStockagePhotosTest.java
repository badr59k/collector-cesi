package com.collector.annonces_service.service;

import com.collector.annonces_service.repository.ObjetsASupprimerRepository;
import com.collector.annonces_service.repository.TachePurge;
import com.collector.annonces_service.stockage.StockageIndisponibleException;
import com.collector.annonces_service.stockage.StockagePhotos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PurgeStockagePhotosTest {

    private static final TachePurge A = new TachePurge("annonces/7/a.png", 1);
    private static final TachePurge B = new TachePurge("annonces/7/b.png", 3);

    @Mock
    private StockagePhotos stockage;
    @Mock
    private ObjetsASupprimerRepository objetsASupprimer;
    @Mock
    private PhotoAnnonceTransactions transactions;

    private GestionnaireTransactionsEspion gestionnaire;
    private PurgeStockagePhotos purge;

    /** Gestionnaire de transactions qui compte les transactions ouvertes et validees. */
    private static final class GestionnaireTransactionsEspion implements PlatformTransactionManager {

        private int ouvertes;
        private int validees;

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            ouvertes++;
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus statut) {
            ouvertes--;
            validees++;
        }

        @Override
        public void rollback(TransactionStatus statut) {
            ouvertes--;
        }
    }

    @BeforeEach
    void creer() {
        gestionnaire = new GestionnaireTransactionsEspion();
        purge = new PurgeStockagePhotos(stockage, objetsASupprimer, transactions, gestionnaire);
    }

    @Test
    void suppressionImmediateRetireLaCleDeLaFile() {
        purge.purgerMaintenant("annonces/7/a.png");

        verify(stockage).supprimer("annonces/7/a.png");
        verify(transactions).retirerDeLaFile("annonces/7/a.png");
    }

    @Test
    void echecDeSuppressionImmediateLaisseLaCleSansErreur() {
        doThrow(new StockageIndisponibleException("indisponible")).when(stockage).supprimer("annonces/7/a.png");

        purge.purgerMaintenant("annonces/7/a.png");

        verify(transactions, never()).retirerDeLaFile(anyString());
    }

    @Test
    void purgePeriodiqueIgnoreeSansStockage() {
        when(stockage.disponible()).thenReturn(false);

        purge.purgerFile();

        verifyNoInteractions(objetsASupprimer);
        assertThat(gestionnaire.validees).isZero();
    }

    @Test
    void purgePeriodiqueSupprimeOuReporteChaqueCleHorsTransaction() {
        List<Integer> transactionsOuvertesPendantLesSuppressions = new ArrayList<>();
        when(stockage.disponible()).thenReturn(true);
        when(objetsASupprimer.prendreLot(PurgeStockagePhotos.TAILLE_LOT, PurgeStockagePhotos.BAIL))
                .thenReturn(List.of(A, B));
        // Une reponse par cle : suppression reussie pour a.png, echec pour b.png.
        doAnswer(appel -> {
            transactionsOuvertesPendantLesSuppressions.add(gestionnaire.ouvertes);
            return null;
        }).when(stockage).supprimer(A.cle());
        doAnswer(appel -> {
            transactionsOuvertesPendantLesSuppressions.add(gestionnaire.ouvertes);
            throw new StockageIndisponibleException("refus");
        }).when(stockage).supprimer(B.cle());
        when(objetsASupprimer.confirmerSuppression(A)).thenReturn(true);
        when(objetsASupprimer.reporter(B)).thenReturn(true);

        purge.purgerFile();

        InOrder ordre = inOrder(objetsASupprimer, stockage);
        ordre.verify(objetsASupprimer).prendreLot(PurgeStockagePhotos.TAILLE_LOT, PurgeStockagePhotos.BAIL);
        ordre.verify(stockage).supprimer(A.cle());
        ordre.verify(objetsASupprimer).confirmerSuppression(A);
        ordre.verify(stockage).supprimer(B.cle());
        ordre.verify(objetsASupprimer).reporter(B);
        verify(objetsASupprimer, never()).confirmerSuppression(B);
        verify(objetsASupprimer, never()).reporter(A);
        verifyNoMoreInteractions(objetsASupprimer);
        // Aucune transaction ouverte pendant les appels au stockage ; trois transactions courtes :
        // prise du lot, confirmation de a.png, report de b.png.
        assertThat(transactionsOuvertesPendantLesSuppressions).containsExactly(0, 0);
        assertThat(gestionnaire.validees).isEqualTo(3);
        assertThat(gestionnaire.ouvertes).isZero();
    }

    @Test
    void lotVideSansAppelAuStockage() {
        when(stockage.disponible()).thenReturn(true);
        when(objetsASupprimer.prendreLot(PurgeStockagePhotos.TAILLE_LOT, PurgeStockagePhotos.BAIL))
                .thenReturn(List.of());

        purge.purgerFile();

        verify(stockage, never()).supprimer(anyString());
        assertThat(gestionnaire.validees).isEqualTo(1);
    }

    @Test
    void confirmationIgnoreeApresUneNouvellePriseDeLaCle() {
        when(stockage.disponible()).thenReturn(true);
        when(objetsASupprimer.prendreLot(PurgeStockagePhotos.TAILLE_LOT, PurgeStockagePhotos.BAIL))
                .thenReturn(List.of(A));
        // Bail depasse : une autre instance a repris la cle, la confirmation ne retire rien.
        when(objetsASupprimer.confirmerSuppression(A)).thenReturn(false);

        purge.purgerFile();

        verify(stockage).supprimer(A.cle());
        verify(objetsASupprimer, never()).reporter(any());
        assertThat(gestionnaire.ouvertes).isZero();
    }

    @Test
    void echecDePostgreSqlApresLaPriseLaisseLesClesSousBail() {
        when(stockage.disponible()).thenReturn(true);
        when(objetsASupprimer.prendreLot(PurgeStockagePhotos.TAILLE_LOT, PurgeStockagePhotos.BAIL))
                .thenReturn(List.of(A, B));
        when(objetsASupprimer.confirmerSuppression(A)).thenThrow(new IllegalStateException("base injoignable"));

        assertThatThrownBy(purge::purgerFile)
                .isInstanceOf(IllegalStateException.class);

        // b.png n'est pas traite : sa prise expirera et une instance la reprendra.
        verify(stockage, never()).supprimer(B.cle());
        assertThat(gestionnaire.ouvertes).isZero();
    }
}
