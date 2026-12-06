package com.collector.annonces_service.service;

import com.collector.annonces_service.dto.AnnonceResponse;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ModerationAnnonceServiceTest {

    private static final String MODERATEUR = "admin-sub";

    @Mock
    private AnnonceRepository annonceRepository;

    @InjectMocks
    private ModerationAnnonceService moderationAnnonceService;

    @Test
    void listeDemandeAuRepositoryLesSeulesAnnoncesEnAttente() {
        when(annonceRepository.findByStatutOrderByIdAsc("EN_ATTENTE"))
                .thenReturn(List.of(annonce(3L, "EN_ATTENTE", "vendeur-sub")));

        assertThat(moderationAnnonceService.listerEnAttente()).containsExactly(
                new AnnonceResponse(3L, "Game Boy DMG-01", "Description", new BigDecimal("140.00"), "EN_ATTENTE"));
        verify(annonceRepository, never()).findAll();
    }

    @Test
    void listeVide() {
        when(annonceRepository.findByStatutOrderByIdAsc("EN_ATTENTE")).thenReturn(List.of());

        assertThat(moderationAnnonceService.listerEnAttente()).isEmpty();
    }

    @Test
    void approbationAppliqueEnAttenteVersPubliee() {
        when(annonceRepository.changerStatutSiModerable(3L, "EN_ATTENTE", "PUBLIEE", MODERATEUR)).thenReturn(1);
        when(annonceRepository.findById(3L)).thenReturn(Optional.of(annonce(3L, "PUBLIEE", "vendeur-sub")));

        assertThat(moderationAnnonceService.approuver(3L, MODERATEUR).statut()).isEqualTo("PUBLIEE");
    }

    @Test
    void refusAppliqueEnAttenteVersRefusee() {
        when(annonceRepository.changerStatutSiModerable(3L, "EN_ATTENTE", "REFUSEE", MODERATEUR)).thenReturn(1);
        when(annonceRepository.findById(3L)).thenReturn(Optional.of(annonce(3L, "REFUSEE", null)));

        assertThat(moderationAnnonceService.refuser(3L, MODERATEUR).statut()).isEqualTo("REFUSEE");
    }

    @Test
    void annonceAbsenteLeveIntrouvable() {
        when(annonceRepository.changerStatutSiModerable(3L, "EN_ATTENTE", "PUBLIEE", MODERATEUR)).thenReturn(0);
        when(annonceRepository.findById(3L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> moderationAnnonceService.approuver(3L, MODERATEUR))
                .isInstanceOf(AnnonceIntrouvableException.class);
    }

    @Test
    void annonceDejaModereeLeveTransitionInterdite() {
        when(annonceRepository.changerStatutSiModerable(3L, "EN_ATTENTE", "REFUSEE", MODERATEUR)).thenReturn(0);
        when(annonceRepository.findById(3L)).thenReturn(Optional.of(annonce(3L, "PUBLIEE", "vendeur-sub")));

        assertThatThrownBy(() -> moderationAnnonceService.refuser(3L, MODERATEUR))
                .isInstanceOf(TransitionStatutInterditeException.class);
    }

    @Test
    void annonceDuModerateurLeveAutoModerationInterdite() {
        when(annonceRepository.changerStatutSiModerable(3L, "EN_ATTENTE", "PUBLIEE", MODERATEUR)).thenReturn(0);
        when(annonceRepository.findById(3L)).thenReturn(Optional.of(annonce(3L, "EN_ATTENTE", MODERATEUR)));

        assertThatThrownBy(() -> moderationAnnonceService.approuver(3L, MODERATEUR))
                .isInstanceOf(AutoModerationInterditeException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void moderationRefuseeSansIdentifiantModerateur(String moderateurId) {
        assertThatThrownBy(() -> moderationAnnonceService.approuver(3L, moderateurId))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> moderationAnnonceService.refuser(3L, moderateurId))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(annonceRepository);
    }

    private static Annonce annonce(Long id, String statut, String vendeurId) {
        Annonce annonce = new Annonce(id, "Game Boy DMG-01", "Description", new BigDecimal("140.00"), statut);
        annonce.setVendeurId(vendeurId);
        return annonce;
    }
}
