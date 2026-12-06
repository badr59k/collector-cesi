package com.collector.annonces_service.service;

import com.collector.annonces_service.dto.AnnonceResponse;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnnonceServiceTest {

    @Mock
    private AnnonceRepository annonceRepository;

    @InjectMocks
    private AnnonceService annonceService;

    @Test
    void listeVideQuandAucuneAnnoncePubliee() {
        when(annonceRepository.findByStatutOrderByIdAsc("PUBLIEE")).thenReturn(List.of());

        assertThat(annonceService.listerAnnonces()).isEmpty();
    }

    @Test
    void listeDemandeAuRepositoryLesSeulesAnnoncesPubliees() {
        when(annonceRepository.findByStatutOrderByIdAsc("PUBLIEE")).thenReturn(List.of(
                annonce(1L, "Game Boy DMG-01", "140.00"),
                annonce(2L, "Vinyle Homework", "180.00")));

        assertThat(annonceService.listerAnnonces()).containsExactly(
                new AnnonceResponse(1L, "Game Boy DMG-01", "Description", new BigDecimal("140.00"), "PUBLIEE"),
                new AnnonceResponse(2L, "Vinyle Homework", "Description", new BigDecimal("180.00"), "PUBLIEE"));
        // Le filtrage est fait par PostgreSQL : jamais de chargement de toutes les annonces.
        verify(annonceRepository, never()).findAll();
    }

    @Test
    void detailPublieeConvertiEnDto() {
        when(annonceRepository.findByIdAndStatut(1L, "PUBLIEE"))
                .thenReturn(Optional.of(annonce(1L, "Game Boy DMG-01", "140.00")));

        assertThat(annonceService.trouverAnnonce(1L)).isEqualTo(
                new AnnonceResponse(1L, "Game Boy DMG-01", "Description", new BigDecimal("140.00"), "PUBLIEE"));
    }

    @Test
    void detailAbsentOuNonPublieLeveAnnonceIntrouvable() {
        // Le repository ne renvoie rien pour une annonce absente comme pour une annonce
        // en attente ou refusee : le service ne peut pas les distinguer, et n'essaie pas.
        when(annonceRepository.findByIdAndStatut(42L, "PUBLIEE")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> annonceService.trouverAnnonce(42L))
                .isInstanceOf(AnnonceIntrouvableException.class);
        verify(annonceRepository, never()).findById(anyLong());
    }

    private static Annonce annonce(Long id, String titre, String prix) {
        return new Annonce(id, titre, "Description", new BigDecimal(prix), "PUBLIEE");
    }
}
