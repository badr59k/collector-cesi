package com.collector.annonces_service.repository;

import com.collector.annonces_service.PostgresDeTest;
import com.collector.annonces_service.model.Annonce;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Requetes du repository sur un vrai PostgreSQL 17, isole dans un conteneur jetable
 * ({@link PostgresDeTest}) : la base du developpeur n'est jamais lue ni modifiee.
 *
 * <p>Le schema est cree par la migration Flyway V1 puis verifie par Hibernate (ddl-auto=validate).
 * Aucune donnee n'est inseree par migration : chaque test part d'une table vide et ses
 * insertions sont annulees a la fin (transaction de @DataJpaTest).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresDeTest.class)
class AnnonceRepositoryTest {

    private static final String PUBLIEE = Annonce.STATUT_PUBLIEE;

    @Autowired
    private AnnonceRepository annonceRepository;

    @Test
    void listeVideQuandAucuneAnnonce() {
        assertThat(annonceRepository.findByStatutOrderByIdAsc(PUBLIEE)).isEmpty();
    }

    @Test
    void listeVideQuandAucuneAnnonceNEstPubliee() {
        annonceRepository.save(annonce("Figurine en moderation", "EN_ATTENTE"));
        annonceRepository.save(annonce("Figurine refusee", "REFUSEE"));
        annonceRepository.save(annonce("Figurine sans statut", null));

        assertThat(annonceRepository.findByStatutOrderByIdAsc(PUBLIEE)).isEmpty();
    }

    @Test
    void listeNeContientQueLesAnnoncesPublieesTrieesParIdentifiant() {
        Annonce premiere = annonceRepository.save(annonce("Game Boy DMG-01", PUBLIEE));
        annonceRepository.save(annonce("Cassette en moderation", "EN_ATTENTE"));
        Annonce seconde = annonceRepository.save(annonce("Vinyle Homework", PUBLIEE));

        assertThat(annonceRepository.findByStatutOrderByIdAsc(PUBLIEE))
                .extracting(Annonce::getId)
                .containsExactly(premiere.getId(), seconde.getId());
    }

    @Test
    void detailPublieeRelu() {
        Annonce enregistree = annonceRepository.saveAndFlush(annonce("Game Boy DMG-01", PUBLIEE));

        assertThat(annonceRepository.findByIdAndStatut(enregistree.getId(), PUBLIEE))
                .get()
                .satisfies(lue -> {
                    assertThat(lue.getTitre()).isEqualTo("Game Boy DMG-01");
                    assertThat(lue.getPrix()).isEqualByComparingTo("140.00");
                });
    }

    @Test
    void detailNonPublieeVideCommeUneAnnonceAbsente() {
        Annonce enAttente = annonceRepository.saveAndFlush(annonce("Cassette en moderation", "EN_ATTENTE"));
        Annonce refusee = annonceRepository.saveAndFlush(annonce("Affiche refusee", "REFUSEE"));

        assertThat(annonceRepository.findByIdAndStatut(enAttente.getId(), PUBLIEE)).isEmpty();
        assertThat(annonceRepository.findByIdAndStatut(refusee.getId(), PUBLIEE)).isEmpty();
    }

    @Test
    void detailAbsentVide() {
        assertThat(annonceRepository.findByIdAndStatut(Long.MAX_VALUE, PUBLIEE)).isEmpty();
    }

    @Test
    void vendeurPersisteEtRelu() {
        Annonce annonce = annonce("Game Boy DMG-01", Annonce.STATUT_EN_ATTENTE);
        annonce.setVendeurId("6f1c2d3e-0000-4000-8000-00000000abcd");
        Long id = annonceRepository.saveAndFlush(annonce).getId();

        assertThat(annonceRepository.findById(id))
                .get()
                .extracting(Annonce::getVendeurId)
                .isEqualTo("6f1c2d3e-0000-4000-8000-00000000abcd");
    }

    @Test
    void annonceHistoriqueSansVendeurToujoursLisible() {
        // Annonces anterieures a V2 : vendeur_id NULL, proprietaire inconnu.
        Annonce historique = annonceRepository.saveAndFlush(annonce("Ancienne annonce", PUBLIEE));

        assertThat(annonceRepository.findByIdAndStatut(historique.getId(), PUBLIEE))
                .get()
                .extracting(Annonce::getVendeurId)
                .isNull();
    }

    private static Annonce annonce(String titre, String statut) {
        return new Annonce(null, titre, "Description", new BigDecimal("140.00"), statut);
    }
}
