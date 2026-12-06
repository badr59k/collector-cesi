package com.collector.annonces_service.service;

import com.collector.annonces_service.dto.AnnonceRequest;
import com.collector.annonces_service.dto.AnnonceResponse;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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

    // --- Creation ---

    private static final AnnonceRequest REQUETE =
            new AnnonceRequest("  Game Boy DMG-01 ", " Console de 1989  ", new BigDecimal("140.00"));

    @Test
    void creationImposeEnAttenteEtLeVendeurDuJwt() {
        when(annonceRepository.save(any(Annonce.class))).thenAnswer(appel -> {
            Annonce aEnregistrer = appel.getArgument(0);
            aEnregistrer.setId(12L);
            return aEnregistrer;
        });

        AnnonceResponse creee = annonceService.creerAnnonce(REQUETE, "vendeur-sub");

        ArgumentCaptor<Annonce> enregistree = ArgumentCaptor.forClass(Annonce.class);
        verify(annonceRepository).save(enregistree.capture());
        assertThat(enregistree.getValue().getStatut()).isEqualTo("EN_ATTENTE");
        assertThat(enregistree.getValue().getVendeurId()).isEqualTo("vendeur-sub");
        assertThat(enregistree.getValue().getId()).isEqualTo(12L);
        assertThat(creee).isEqualTo(
                new AnnonceResponse(12L, "Game Boy DMG-01", "Console de 1989", new BigDecimal("140.00"), "EN_ATTENTE"));
    }

    @Test
    void creationNeFixeJamaisLIdentifiantCoteClient() {
        when(annonceRepository.save(any(Annonce.class))).thenAnswer(appel -> appel.getArgument(0));

        annonceService.creerAnnonce(REQUETE, "vendeur-sub");

        ArgumentCaptor<Annonce> enregistree = ArgumentCaptor.forClass(Annonce.class);
        verify(annonceRepository).save(enregistree.capture());
        // Identifiant attribue par PostgreSQL : jamais une mise a jour d'une annonce existante.
        assertThat(enregistree.getValue().getId()).isNull();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void creationRefuseeSansIdentifiantVendeur(String vendeurId) {
        assertThatThrownBy(() -> annonceService.creerAnnonce(REQUETE, vendeurId))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(annonceRepository);
    }

    // --- Modification ---

    @Test
    void modificationParLeProprietaireRemetEnAttenteEtConserveIdEtVendeur() {
        Annonce publiee = annonce(7L, "Ancien titre", "99.00");
        publiee.setVendeurId("vendeur-sub");
        when(annonceRepository.findByIdAndVendeurId(7L, "vendeur-sub")).thenReturn(Optional.of(publiee));

        AnnonceResponse modifiee = annonceService.modifierAnnonce(7L, REQUETE, "vendeur-sub");

        assertThat(modifiee).isEqualTo(
                new AnnonceResponse(7L, "Game Boy DMG-01", "Console de 1989", new BigDecimal("140.00"), "EN_ATTENTE"));
        assertThat(publiee.getId()).isEqualTo(7L);
        assertThat(publiee.getVendeurId()).isEqualTo("vendeur-sub");
        assertThat(publiee.getStatut()).isEqualTo(Annonce.STATUT_EN_ATTENTE);
    }

    @Test
    void modificationIntrouvablePourUnAutreVendeurOuUneAnnonceAbsente() {
        // Le repository filtre deja sur le proprietaire : absente, d'un autre vendeur ou sans
        // proprietaire donnent le meme resultat vide, donc la meme 404.
        when(annonceRepository.findByIdAndVendeurId(7L, "autre-sub")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> annonceService.modifierAnnonce(7L, REQUETE, "autre-sub"))
                .isInstanceOf(AnnonceIntrouvableException.class);
        // Aucune recherche sans filtre proprietaire, aucune ecriture.
        verify(annonceRepository, never()).findById(anyLong());
        verify(annonceRepository, never()).save(any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void modificationRefuseeSansIdentifiantVendeur(String vendeurId) {
        assertThatThrownBy(() -> annonceService.modifierAnnonce(7L, REQUETE, vendeurId))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(annonceRepository);
    }

    // --- Suppression ---

    @Test
    void suppressionParLeProprietaire() {
        Annonce annonce = annonce(7L, "Game Boy DMG-01", "140.00");
        annonce.setVendeurId("vendeur-sub");
        when(annonceRepository.findByIdAndVendeurId(7L, "vendeur-sub")).thenReturn(Optional.of(annonce));

        annonceService.supprimerAnnonce(7L, "vendeur-sub");

        verify(annonceRepository).delete(annonce);
    }

    @Test
    void suppressionIntrouvableNeSupprimeRien() {
        when(annonceRepository.findByIdAndVendeurId(7L, "autre-sub")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> annonceService.supprimerAnnonce(7L, "autre-sub"))
                .isInstanceOf(AnnonceIntrouvableException.class);
        verify(annonceRepository, never()).delete(any());
        verify(annonceRepository, never()).deleteById(anyLong());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void suppressionRefuseeSansIdentifiantVendeur(String vendeurId) {
        assertThatThrownBy(() -> annonceService.supprimerAnnonce(7L, vendeurId))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(annonceRepository);
    }

    // --- Annonces du vendeur ---

    @Test
    void mesAnnoncesConvertiesEnDtoDansLOrdreDuRepository() {
        Annonce refusee = annonce(9L, "Refusee", "10.00");
        refusee.setStatut(Annonce.STATUT_REFUSEE);
        refusee.setVendeurId("vendeur-sub");
        Annonce enAttente = annonce(4L, "En attente", "20.00");
        enAttente.setStatut(Annonce.STATUT_EN_ATTENTE);
        enAttente.setVendeurId("vendeur-sub");
        when(annonceRepository.findByVendeurIdOrderByIdDesc("vendeur-sub")).thenReturn(List.of(refusee, enAttente));

        assertThat(annonceService.listerMesAnnonces("vendeur-sub")).containsExactly(
                new AnnonceResponse(9L, "Refusee", "Description", new BigDecimal("10.00"), "REFUSEE"),
                new AnnonceResponse(4L, "En attente", "Description", new BigDecimal("20.00"), "EN_ATTENTE"));
        // Filtre fait en base : aucune lecture de tout le catalogue.
        verify(annonceRepository, never()).findAll();
    }

    @Test
    void mesAnnoncesVidesPourUnVendeurSansAnnonce() {
        when(annonceRepository.findByVendeurIdOrderByIdDesc("vendeur-sub")).thenReturn(List.of());

        assertThat(annonceService.listerMesAnnonces("vendeur-sub")).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void mesAnnoncesRefuseesSansIdentifiantVendeur(String vendeurId) {
        // Un null atteignant le repository deviendrait "vendeur_id IS NULL" (annonces historiques).
        assertThatThrownBy(() -> annonceService.listerMesAnnonces(vendeurId))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(annonceRepository);
    }

    private static Annonce annonce(Long id, String titre, String prix) {
        return new Annonce(id, titre, "Description", new BigDecimal(prix), "PUBLIEE");
    }
}
