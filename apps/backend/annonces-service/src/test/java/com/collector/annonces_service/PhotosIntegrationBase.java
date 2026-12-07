package com.collector.annonces_service;

import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import com.collector.annonces_service.stockage.StockageMemoireDeTest;
import com.collector.annonces_service.stockage.StockagePhotosMemoire;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Base des tests d'integration des photos : PostgreSQL 17 reel (Testcontainers, Flyway V1 a V3)
 * et stockage S3 isole en memoire. Pas de transaction de test : le service enchaine plusieurs
 * transactions et des appels au stockage, comme en production. Les donnees creees sont
 * supprimees apres chaque test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresDeTest.class, StockageMemoireDeTest.class})
// La purge periodique est declenchee explicitement par les tests.
@TestPropertySource(properties = "collector.photos.purge.delai=PT1H")
public abstract class PhotosIntegrationBase {

    protected static final String VENDEUR = "6f1c2d3e-0000-4000-8000-00000000abcd";
    protected static final String AUTRE_VENDEUR = "0a0b0c0d-0000-4000-8000-00000000ffff";
    protected static final String ADMIN = "a0000000-0000-4000-8000-000000000001";

    @Autowired
    protected AnnonceRepository annonceRepository;

    @Autowired
    protected StockagePhotosMemoire stockage;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final List<Long> annoncesCreees = new ArrayList<>();

    @AfterEach
    void nettoyer() {
        stockage.reinitialiser();
        for (Long id : annoncesCreees) {
            if (annonceRepository.existsById(id)) {
                annonceRepository.deleteById(id);
            }
            new TransactionTemplate(transactionManager).executeWithoutResult(statut -> entityManager
                    .createNativeQuery("DELETE FROM objet_stockage_a_supprimer WHERE cle_objet LIKE :prefixe")
                    .setParameter("prefixe", prefixe(id) + "%")
                    .executeUpdate());
        }
    }

    protected long creerAnnonce(String statut, String vendeurId) {
        Annonce annonce = new Annonce(null, "Game Boy DMG-01", "Console de 1989", new BigDecimal("140.00"), statut);
        annonce.setVendeurId(vendeurId);
        long id = annonceRepository.save(annonce).getId();
        annoncesCreees.add(id);
        return id;
    }

    protected String statut(long annonceId) {
        return annonceRepository.findById(annonceId).orElseThrow().getStatut();
    }

    protected static String prefixe(long annonceId) {
        return "annonces/" + annonceId + "/";
    }

    /** Objets presents dans le bucket pour cette annonce. */
    protected Set<String> objets(long annonceId) {
        return stockage.cles().stream().filter(cle -> cle.startsWith(prefixe(annonceId))).collect(Collectors.toSet());
    }

    /** Cles de cette annonce en attente dans la file de suppression. */
    @SuppressWarnings("unchecked")
    protected List<String> fileDeSuppression(long annonceId) {
        return new TransactionTemplate(transactionManager).execute(statut -> entityManager
                .createNativeQuery("SELECT cle_objet FROM objet_stockage_a_supprimer WHERE cle_objet LIKE :prefixe")
                .setParameter("prefixe", prefixe(annonceId) + "%")
                .getResultList());
    }

    /** Nombre de photos en base pour cette annonce. */
    protected long photosEnBase(long annonceId) {
        return new TransactionTemplate(transactionManager).execute(statut -> ((Number) entityManager
                .createNativeQuery("SELECT count(*) FROM photo_annonce WHERE annonce_id = :id")
                .setParameter("id", annonceId)
                .getSingleResult()).longValue());
    }
}
