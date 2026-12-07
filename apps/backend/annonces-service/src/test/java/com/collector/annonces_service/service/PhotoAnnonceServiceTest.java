package com.collector.annonces_service.service;

import com.collector.annonces_service.dto.PhotoResponse;
import com.collector.annonces_service.image.FormatImage;
import com.collector.annonces_service.image.ImageValidee;
import com.collector.annonces_service.image.PhotoInvalideException;
import com.collector.annonces_service.image.ValidateurImage;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.model.PhotoAnnonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import com.collector.annonces_service.repository.PhotoAnnonceRepository;
import com.collector.annonces_service.stockage.ObjetIntrouvableException;
import com.collector.annonces_service.stockage.StockageIndisponibleException;
import com.collector.annonces_service.stockage.StockagePhotos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PhotoAnnonceServiceTest {

    private static final String VENDEUR = "vendeur-sub";
    private static final byte[] OCTETS = {1, 2, 3};
    private static final ImageValidee IMAGE = new ImageValidee(FormatImage.PNG, OCTETS, 64, 48);

    @Mock
    private AnnonceRepository annonceRepository;
    @Mock
    private PhotoAnnonceRepository photoRepository;
    @Mock
    private PhotoAnnonceTransactions transactions;
    @Mock
    private PurgeStockagePhotos purge;
    @Mock
    private StockagePhotos stockage;
    @Mock
    private ValidateurImage validateur;

    @InjectMocks
    private PhotoAnnonceService service;

    @BeforeEach
    void stockageDisponible() {
        when(stockage.disponible()).thenReturn(true);
        when(validateur.valider(OCTETS, "image/png")).thenReturn(IMAGE);
    }

    private static PhotoAnnonce photo(long id, long annonceId, String cle) {
        PhotoAnnonce photo = new PhotoAnnonce(annonceId, cle, "image/png", 3, 64, 48, (short) 1);
        org.springframework.test.util.ReflectionTestUtils.setField(photo, "id", id);
        return photo;
    }

    private static Annonce annonce(String statut) {
        Annonce annonce = new Annonce(7L, "Titre", "Description", new BigDecimal("10.00"), statut);
        annonce.setVendeurId(VENDEUR);
        return annonce;
    }

    // --- Ajout ---

    @Test
    void ajoutDansLOrdreControleValidationReservationDepotEnregistrement() {
        when(transactions.enregistrer(eq(7L), eq(VENDEUR), anyString(), eq(IMAGE)))
                .thenAnswer(appel -> photo(11L, 7L, appel.getArgument(2)));

        PhotoResponse reponse = service.ajouterPhoto(7L, OCTETS, "image/png", VENDEUR);

        ArgumentCaptor<String> cle = ArgumentCaptor.forClass(String.class);
        InOrder ordre = inOrder(transactions, validateur, stockage);
        ordre.verify(transactions).verifierAjoutPossible(7L, VENDEUR);
        ordre.verify(validateur).valider(OCTETS, "image/png");
        ordre.verify(transactions).reserver(cle.capture());
        ordre.verify(stockage).deposer(cle.getValue(), OCTETS, "image/png");
        ordre.verify(transactions).enregistrer(7L, VENDEUR, cle.getValue(), IMAGE);
        // Cle imprevisible, rangee par annonce, avec l'extension du format detecte.
        assertThat(cle.getValue()).matches("annonces/7/[0-9a-f-]{36}\\.png");
        assertThat(reponse.contenu()).isEqualTo("/api/annonces/7/photos/11/contenu");
        verify(purge, never()).purgerMaintenant(anyString());
    }

    @Test
    void deuxAjoutsUtilisentDesClesDifferentes() {
        when(transactions.enregistrer(anyLong(), anyString(), anyString(), any()))
                .thenAnswer(appel -> photo(11L, 7L, appel.getArgument(2)));

        service.ajouterPhoto(7L, OCTETS, "image/png", VENDEUR);
        service.ajouterPhoto(7L, OCTETS, "image/png", VENDEUR);

        ArgumentCaptor<String> cles = ArgumentCaptor.forClass(String.class);
        verify(transactions, org.mockito.Mockito.times(2)).reserver(cles.capture());
        assertThat(cles.getAllValues().get(0)).isNotEqualTo(cles.getAllValues().get(1));
    }

    @Test
    void stockageNonConfigureRefuseAvantToutTraitement() {
        when(stockage.disponible()).thenReturn(false);

        assertThatThrownBy(() -> service.ajouterPhoto(7L, OCTETS, "image/png", VENDEUR))
                .isInstanceOf(StockageIndisponibleException.class);
        verifyNoInteractions(transactions, validateur);
    }

    @Test
    void annonceDUnAutreVendeurRefuseeAvantValidation() {
        doThrow(new AnnonceIntrouvableException(7L)).when(transactions).verifierAjoutPossible(7L, VENDEUR);

        assertThatThrownBy(() -> service.ajouterPhoto(7L, OCTETS, "image/png", VENDEUR))
                .isInstanceOf(AnnonceIntrouvableException.class);
        verifyNoInteractions(validateur);
        verify(stockage, never()).deposer(anyString(), any(), anyString());
    }

    @Test
    void imageInvalideRefuseeSansDepot() {
        when(validateur.valider(OCTETS, "image/png")).thenThrow(new PhotoInvalideException("Image corrompue"));

        assertThatThrownBy(() -> service.ajouterPhoto(7L, OCTETS, "image/png", VENDEUR))
                .isInstanceOf(PhotoInvalideException.class);
        verify(transactions, never()).reserver(anyString());
        verify(stockage, never()).deposer(anyString(), any(), anyString());
    }

    @Test
    void echecDuDepotSupprimeLObjetEventuelSansEnregistrer() {
        doThrow(new StockageIndisponibleException("Depot impossible"))
                .when(stockage).deposer(anyString(), any(), anyString());

        assertThatThrownBy(() -> service.ajouterPhoto(7L, OCTETS, "image/png", VENDEUR))
                .isInstanceOf(StockageIndisponibleException.class);

        ArgumentCaptor<String> cle = ArgumentCaptor.forClass(String.class);
        verify(transactions).reserver(cle.capture());
        verify(purge).purgerMaintenant(cle.getValue());
        verify(transactions, never()).enregistrer(anyLong(), anyString(), anyString(), any());
    }

    @Test
    void echecDEnregistrementCompenseParLaSuppressionDeLObjet() {
        when(transactions.enregistrer(anyLong(), anyString(), anyString(), any()))
                .thenThrow(new LimitePhotosAtteinteException(7L));

        assertThatThrownBy(() -> service.ajouterPhoto(7L, OCTETS, "image/png", VENDEUR))
                .isInstanceOf(LimitePhotosAtteinteException.class);

        ArgumentCaptor<String> cle = ArgumentCaptor.forClass(String.class);
        verify(stockage).deposer(cle.capture(), any(), anyString());
        InOrder ordre = inOrder(transactions, purge);
        ordre.verify(transactions).planifierSuppression(cle.getValue());
        ordre.verify(purge).purgerMaintenant(cle.getValue());
    }

    @Test
    void compensationMaintenueMemeSiLaBaseEstIndisponible() {
        when(transactions.enregistrer(anyLong(), anyString(), anyString(), any()))
                .thenThrow(new IllegalStateException("base indisponible"));
        doThrow(new IllegalStateException("base indisponible")).when(transactions).planifierSuppression(anyString());

        assertThatThrownBy(() -> service.ajouterPhoto(7L, OCTETS, "image/png", VENDEUR))
                .isInstanceOf(IllegalStateException.class);
        // La reservation deja enregistree assure la purge ; la suppression est tout de meme tentee.
        verify(purge).purgerMaintenant(anyString());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    void ajoutRefuseSansIdentifiantVendeur(String vendeurId) {
        assertThatThrownBy(() -> service.ajouterPhoto(7L, OCTETS, "image/png", vendeurId))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(transactions);
    }

    // --- Lecture ---

    @Test
    void listeDesPhotosDUneAnnoncePubliee() {
        when(annonceRepository.findById(7L)).thenReturn(Optional.of(annonce(Annonce.STATUT_PUBLIEE)));
        when(photoRepository.findByAnnonceIdOrderByOrdreAsc(7L)).thenReturn(List.of(photo(11L, 7L, "annonces/7/a.png")));

        List<PhotoResponse> photos = service.listerPhotos(7L, Lecteur.anonyme());

        assertThat(photos).extracting(PhotoResponse::id).containsExactly(11L);
    }

    @Test
    void annonceNonVisibleTraiteeCommeInexistante() {
        when(annonceRepository.findById(7L)).thenReturn(Optional.of(annonce(Annonce.STATUT_EN_ATTENTE)));
        when(annonceRepository.findById(8L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.listerPhotos(7L, Lecteur.anonyme()))
                .isInstanceOf(AnnonceIntrouvableException.class);
        assertThatThrownBy(() -> service.listerPhotos(8L, Lecteur.anonyme()))
                .isInstanceOf(AnnonceIntrouvableException.class);
        verifyNoInteractions(photoRepository);
    }

    @Test
    void photoTrouveeSeulementDansSonAnnonce() {
        when(annonceRepository.findById(7L)).thenReturn(Optional.of(annonce(Annonce.STATUT_PUBLIEE)));
        when(photoRepository.findByIdAndAnnonceId(11L, 7L)).thenReturn(Optional.of(photo(11L, 7L, "annonces/7/a.png")));
        when(photoRepository.findByIdAndAnnonceId(12L, 7L)).thenReturn(Optional.empty());

        assertThat(service.trouverPhoto(7L, 11L, Lecteur.anonyme()).publique()).isTrue();
        assertThatThrownBy(() -> service.trouverPhoto(7L, 12L, Lecteur.anonyme()))
                .isInstanceOf(PhotoIntrouvableException.class);
    }

    @Test
    void photoPriveeConsultableParSonProprietaire() {
        when(annonceRepository.findById(7L)).thenReturn(Optional.of(annonce(Annonce.STATUT_EN_ATTENTE)));
        when(photoRepository.findByIdAndAnnonceId(11L, 7L)).thenReturn(Optional.of(photo(11L, 7L, "annonces/7/a.png")));

        assertThat(service.trouverPhoto(7L, 11L, new Lecteur(VENDEUR, true, false)).publique()).isFalse();
    }

    @Test
    void contenuLuDansLeStockage() {
        InputStream flux = new ByteArrayInputStream(OCTETS);
        when(stockage.lire("annonces/7/a.png")).thenReturn(flux);

        assertThat(service.ouvrirContenu(photo(11L, 7L, "annonces/7/a.png"))).isSameAs(flux);
    }

    @Test
    void objetAbsentDuStockageDonneUnePhotoIntrouvable() {
        when(stockage.lire("annonces/7/a.png")).thenThrow(new ObjetIntrouvableException("annonces/7/a.png"));

        assertThatThrownBy(() -> service.ouvrirContenu(photo(11L, 7L, "annonces/7/a.png")))
                .isInstanceOf(PhotoIntrouvableException.class);
    }

    // --- Suppression ---

    @Test
    void suppressionEnBasePuisDansLeStockage() {
        when(transactions.supprimer(7L, 11L, VENDEUR)).thenReturn("annonces/7/a.png");

        service.supprimerPhoto(7L, 11L, VENDEUR);

        InOrder ordre = inOrder(transactions, purge);
        ordre.verify(transactions).supprimer(7L, 11L, VENDEUR);
        ordre.verify(purge).purgerMaintenant("annonces/7/a.png");
    }

    @Test
    void suppressionRefuseePourUnePhotoDUneAutreAnnonce() {
        when(transactions.supprimer(7L, 99L, VENDEUR)).thenThrow(new PhotoIntrouvableException(99L));

        assertThatThrownBy(() -> service.supprimerPhoto(7L, 99L, VENDEUR))
                .isInstanceOf(PhotoIntrouvableException.class);
        verifyNoInteractions(purge);
    }
}
