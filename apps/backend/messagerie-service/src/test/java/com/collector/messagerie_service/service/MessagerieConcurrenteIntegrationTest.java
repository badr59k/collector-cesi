package com.collector.messagerie_service.service;

import com.collector.messagerie_service.PostgresDeTest;
import com.collector.messagerie_service.dto.MessageResponse;
import com.collector.messagerie_service.annonce.AnnonceContact;
import com.collector.messagerie_service.annonce.ResolveurAnnonce;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Concurrence de la messagerie sur PostgreSQL 17 (Testcontainers), dans de vraies transactions
 * separees (pas de transaction de test englobante). annonces-service est simule ; les conversations
 * creees (et leurs messages, par cascade locale) sont supprimees apres chaque test.
 */
@SpringBootTest
@Import(PostgresDeTest.class)
class MessagerieConcurrenteIntegrationTest {

    private static final String VENDEUR = "50000000-0000-4000-8000-00000000d001";
    private static final String ACHETEUR = "b0000000-0000-4000-8000-00000000d002";
    private static final int SIMULTANES = 8;
    private static final long DELAI_SECONDES = 20;

    @Autowired
    private MessagerieService messagerieService;

    @MockitoBean
    private ResolveurAnnonce resolveurAnnonce;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @PersistenceContext
    private EntityManager entityManager;

    /** Identifiants d'annonces propres a cette classe. */
    private static final AtomicLong ANNONCES = new AtomicLong(920_000);
    private final ExecutorService executeur = Executors.newFixedThreadPool(SIMULTANES);

    @AfterEach
    void nettoyer() {
        executeur.shutdownNow();
        new TransactionTemplate(transactionManager).executeWithoutResult(etat -> entityManager
                .createNativeQuery("DELETE FROM conversation WHERE annonce_id >= 920000 AND annonce_id < 930000")
                .executeUpdate());
    }

    /** Annonce publiee simulee cote annonces-service. */
    private long annoncePubliee() {
        long id = ANNONCES.incrementAndGet();
        when(resolveurAnnonce.resoudre(id)).thenReturn(Optional.of(new AnnonceContact(id, AnnonceContact.PUBLIEE, VENDEUR)));
        return id;
    }

    /** Lance les taches au meme instant (barriere) et renvoie leurs resultats. */
    private <T> List<T> simultanement(List<Callable<T>> taches) throws Exception {
        CyclicBarrier depart = new CyclicBarrier(taches.size());
        List<Future<T>> futurs = new ArrayList<>();
        for (Callable<T> tache : taches) {
            futurs.add(executeur.submit(() -> {
                depart.await(DELAI_SECONDES, TimeUnit.SECONDS);
                return tache.call();
            }));
        }
        List<T> resultats = new ArrayList<>();
        for (Future<T> futur : futurs) {
            resultats.add(futur.get(DELAI_SECONDES, TimeUnit.SECONDS));
        }
        return resultats;
    }

    private long compter(String sql) {
        return new TransactionTemplate(transactionManager).execute(etat ->
                ((Number) entityManager.createNativeQuery(sql).getSingleResult()).longValue());
    }

    @Test
    void creationsSimultaneesUneSeuleConversationSansErreur() throws Exception {
        for (int tour = 0; tour < 10; tour++) {
            long annonce = annoncePubliee();
            List<Callable<OuvertureConversation>> taches = new ArrayList<>();
            for (int i = 0; i < SIMULTANES; i++) {
                taches.add(() -> messagerieService.ouvrirConversation(annonce, ACHETEUR));
            }

            List<OuvertureConversation> ouvertures = simultanement(taches);

            // Toutes les demandes aboutissent (aucune erreur serveur), une seule cree la conversation.
            assertThat(ouvertures).filteredOn(OuvertureConversation::creee).hasSize(1);
            assertThat(ouvertures).extracting(o -> o.conversation().id()).containsOnly(ouvertures.get(0).conversation().id());
            assertThat(compter("SELECT count(*) FROM conversation WHERE annonce_id = " + annonce)).isEqualTo(1);
        }
    }

    @Test
    void envoisSimultanesTousPersistesDansUnOrdreChronologiqueStable() throws Exception {
        long conversation = messagerieService.ouvrirConversation(annoncePubliee(), ACHETEUR).conversation().id();
        List<Callable<MessageResponse>> taches = new ArrayList<>();
        for (int i = 0; i < SIMULTANES; i++) {
            String expediteur = i % 2 == 0 ? ACHETEUR : VENDEUR;
            String texte = "Message " + i;
            taches.add(() -> messagerieService.envoyerMessage(conversation, expediteur, texte));
        }

        List<MessageResponse> envoyes = simultanement(taches);

        assertThat(envoyes).hasSize(SIMULTANES);
        assertThat(compter("SELECT count(*) FROM message WHERE conversation_id = " + conversation)).isEqualTo(SIMULTANES);
        // Envois serialises par le verrou de la conversation : aucune date ne recule dans l'ordre des identifiants.
        assertThat(compter("SELECT count(*) FROM (SELECT created_at < lag(created_at) OVER (ORDER BY id) AS recul "
                + "FROM message WHERE conversation_id = " + conversation + ") dates WHERE recul")).isZero();
        // L'historique pagine renvoie chaque message une seule fois, dans le meme ordre.
        List<Long> pageUne = messagerieService.listerMessages(conversation, VENDEUR, 0, 5).elements().stream()
                .map(MessageResponse::id).toList();
        List<Long> pageDeux = messagerieService.listerMessages(conversation, VENDEUR, 1, 5).elements().stream()
                .map(MessageResponse::id).toList();
        List<Long> tous = new ArrayList<>(pageUne);
        tous.addAll(pageDeux);
        assertThat(tous).hasSize(SIMULTANES).doesNotHaveDuplicates().isSorted();
    }
}
