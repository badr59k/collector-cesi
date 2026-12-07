package com.collector.annonces_service.service;

import com.collector.annonces_service.image.FormatImage;
import com.collector.annonces_service.image.ImageValidee;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.model.PhotoAnnonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import com.collector.annonces_service.repository.ObjetsASupprimerRepository;
import com.collector.annonces_service.repository.PhotoAnnonceRepository;
import com.collector.annonces_service.stockage.StockageIndisponibleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PhotoAnnonceTransactionsTest {

    private static final String VENDEUR = "vendeur-sub";
    private static final String CLE = "annonces/7/a.webp";
    private static final ImageValidee IMAGE = new ImageValidee(FormatImage.WEBP, new byte[] {1, 2}, 1, 1);

    @Mock
    private AnnonceRepository annonceRepository;
    @Mock
    private PhotoAnnonceRepository photoRepository;
    @Mock
    private ObjetsASupprimerRepository objetsASupprimer;

    @InjectMocks
    private PhotoAnnonceTransactions transactions;

    private static Annonce annonce(String statut) {
        Annonce annonce = new Annonce(7L, "Titre", "Description", new BigDecimal("10.00"), statut);
        annonce.setVendeurId(VENDEUR);
        return annonce;
    }

    @ParameterizedTest
    @ValueSource(strings = {Annonce.STATUT_PUBLIEE, Annonce.STATUT_REFUSEE, Annonce.STATUT_EN_ATTENTE})
    void enregistrementSousVerrouPremierePositionLibreEtRetourEnAttente(String statut) {
        Annonce annonce = annonce(statut);
        when(annonceRepository.verrouillerAnnonceDuVendeur(7L, VENDEUR)).thenReturn(Optional.of(annonce));
        when(photoRepository.ordresOccupes(7L)).thenReturn(List.of((short) 1, (short) 3));
        when(photoRepository.saveAndFlush(any(PhotoAnnonce.class))).thenAnswer(appel -> appel.getArgument(0));
        when(objetsASupprimer.leverReservation(CLE)).thenReturn(true);

        PhotoAnnonce photo = transactions.enregistrer(7L, VENDEUR, CLE, IMAGE);

        assertThat(photo.getOrdre()).isEqualTo((short) 2);
        assertThat(photo.getCleObjet()).isEqualTo(CLE);
        assertThat(photo.getTypeMime()).isEqualTo("image/webp");
        assertThat(photo.getTaille()).isEqualTo(2);
        assertThat(annonce.getStatut()).isEqualTo(Annonce.STATUT_EN_ATTENTE);
        verify(objetsASupprimer).leverReservation(CLE);
    }

    @Test
    void enregistrementRefuseSiLaPurgeAPrisLaReservation() {
        when(annonceRepository.verrouillerAnnonceDuVendeur(7L, VENDEUR))
                .thenReturn(Optional.of(annonce(Annonce.STATUT_EN_ATTENTE)));
        when(photoRepository.ordresOccupes(7L)).thenReturn(List.of());
        when(photoRepository.saveAndFlush(any(PhotoAnnonce.class))).thenAnswer(appel -> appel.getArgument(0));
        // Depot plus long que la reservation : la purge a pris la cle, l'objet est peut-etre supprime.
        when(objetsASupprimer.leverReservation(CLE)).thenReturn(false);

        // L'exception annule la transaction : la photo inseree n'est pas validee.
        assertThatThrownBy(() -> transactions.enregistrer(7L, VENDEUR, CLE, IMAGE))
                .isInstanceOf(StockageIndisponibleException.class);
    }

    @Test
    void sixiemePhotoRefusee() {
        when(annonceRepository.verrouillerAnnonceDuVendeur(7L, VENDEUR))
                .thenReturn(Optional.of(annonce(Annonce.STATUT_PUBLIEE)));
        when(photoRepository.ordresOccupes(7L))
                .thenReturn(List.of((short) 1, (short) 2, (short) 3, (short) 4, (short) 5));

        assertThatThrownBy(() -> transactions.enregistrer(7L, VENDEUR, CLE, IMAGE))
                .isInstanceOf(LimitePhotosAtteinteException.class);
        verify(photoRepository, never()).saveAndFlush(any());
        verify(objetsASupprimer, never()).leverReservation(CLE);
    }

    @Test
    void enregistrementRefusePourUneAnnonceDUnAutreVendeur() {
        when(annonceRepository.verrouillerAnnonceDuVendeur(7L, VENDEUR)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transactions.enregistrer(7L, VENDEUR, CLE, IMAGE))
                .isInstanceOf(AnnonceIntrouvableException.class);
        verify(photoRepository, never()).saveAndFlush(any());
    }

    @Test
    void controleRapideDuProprietaireEtDeLaLimite() {
        when(annonceRepository.findByIdAndVendeurId(7L, VENDEUR)).thenReturn(Optional.of(annonce(Annonce.STATUT_PUBLIEE)));
        when(photoRepository.countByAnnonceId(7L)).thenReturn(4L, 5L);

        transactions.verifierAjoutPossible(7L, VENDEUR);
        assertThatThrownBy(() -> transactions.verifierAjoutPossible(7L, VENDEUR))
                .isInstanceOf(LimitePhotosAtteinteException.class);
    }

    @Test
    void controleRapideRefuseUneAnnonceAbsente() {
        when(annonceRepository.findByIdAndVendeurId(7L, VENDEUR)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transactions.verifierAjoutPossible(7L, VENDEUR))
                .isInstanceOf(AnnonceIntrouvableException.class);
    }

    @Test
    void suppressionDUnePhotoDeLAnnonceEtRetourEnAttente() {
        Annonce annonce = annonce(Annonce.STATUT_PUBLIEE);
        PhotoAnnonce photo = new PhotoAnnonce(7L, CLE, "image/webp", 2, 1, 1, (short) 1);
        when(annonceRepository.verrouillerAnnonceDuVendeur(7L, VENDEUR)).thenReturn(Optional.of(annonce));
        when(photoRepository.findByIdAndAnnonceId(11L, 7L)).thenReturn(Optional.of(photo));

        assertThat(transactions.supprimer(7L, 11L, VENDEUR)).isEqualTo(CLE);

        verify(photoRepository).delete(photo);
        verify(photoRepository).flush();
        assertThat(annonce.getStatut()).isEqualTo(Annonce.STATUT_EN_ATTENTE);
    }

    @Test
    void suppressionRefuseePourUnePhotoDUneAutreAnnonce() {
        Annonce annonce = annonce(Annonce.STATUT_PUBLIEE);
        when(annonceRepository.verrouillerAnnonceDuVendeur(7L, VENDEUR)).thenReturn(Optional.of(annonce));
        when(photoRepository.findByIdAndAnnonceId(99L, 7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transactions.supprimer(7L, 99L, VENDEUR))
                .isInstanceOf(PhotoIntrouvableException.class);
        verify(photoRepository, never()).delete(any());
        assertThat(annonce.getStatut()).isEqualTo(Annonce.STATUT_PUBLIEE);
    }

    @Test
    void suppressionRefuseePourUneAnnonceDUnAutreVendeur() {
        when(annonceRepository.verrouillerAnnonceDuVendeur(7L, VENDEUR)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transactions.supprimer(7L, 11L, VENDEUR))
                .isInstanceOf(AnnonceIntrouvableException.class);
    }

    @Test
    void reservationCompensationEtRetraitDelegues() {
        transactions.reserver(CLE);
        transactions.planifierSuppression(CLE);
        transactions.retirerDeLaFile(CLE);

        ArgumentCaptor<java.time.Duration> delai = ArgumentCaptor.forClass(java.time.Duration.class);
        verify(objetsASupprimer).reserver(org.mockito.ArgumentMatchers.eq(CLE), delai.capture());
        assertThat(delai.getValue()).isEqualTo(PhotoAnnonceTransactions.DELAI_RESERVATION);
        verify(objetsASupprimer).planifierMaintenant(CLE);
        verify(objetsASupprimer).retirer(CLE);
    }
}
