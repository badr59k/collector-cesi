package com.collector.annonces_service.service;

import com.collector.annonces_service.PhotosIntegrationBase;
import com.collector.annonces_service.dto.PhotoResponse;
import com.collector.annonces_service.image.ImagesDeTest;
import com.collector.annonces_service.model.Annonce;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Envois simultanes de photos, dans de vraies transactions separees sur PostgreSQL 17 : la limite
 * de 5 photos est garantie par le serveur (verrou de l'annonce, contrainte d'unicite) et les objets
 * des envois refuses sont supprimes du bucket.
 */
class PhotoConcurrenteIntegrationTest extends PhotosIntegrationBase {

    private static final int ENVOIS = 7;
    private static final long DELAI_SECONDES = 30;

    @Autowired
    private PhotoAnnonceService photoService;

    private final ExecutorService executeur = Executors.newFixedThreadPool(ENVOIS);

    @AfterEach
    void arreter() {
        executeur.shutdownNow();
    }

    /** Lance les envois en meme temps ; renvoie le nombre de succes. */
    private int envoyerSimultanement(long annonceId, int nombre) throws Exception {
        CyclicBarrier depart = new CyclicBarrier(nombre);
        byte[] png = ImagesDeTest.png(32, 32);
        List<Future<PhotoResponse>> envois = new ArrayList<>();
        for (int i = 0; i < nombre; i++) {
            envois.add(executeur.submit(() -> {
                depart.await(DELAI_SECONDES, TimeUnit.SECONDS);
                return photoService.ajouterPhoto(annonceId, png, "image/png", VENDEUR);
            }));
        }
        int succes = 0;
        for (Future<PhotoResponse> envoi : envois) {
            try {
                envoi.get(DELAI_SECONDES, TimeUnit.SECONDS);
                succes++;
            } catch (ExecutionException echec) {
                assertThat(echec.getCause()).isInstanceOf(LimitePhotosAtteinteException.class);
            }
        }
        return succes;
    }

    @Test
    void envoisSimultanesSurUneAnnonceVideAuPlusCinqPhotos() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);

        int succes = envoyerSimultanement(id, ENVOIS);

        assertThat(succes).isEqualTo(5);
        assertThat(photosEnBase(id)).isEqualTo(5);
        assertThat(photoService.listerPhotos(id, new Lecteur(VENDEUR, true, false)))
                .extracting(PhotoResponse::ordre)
                .containsExactly(1, 2, 3, 4, 5);
        // Les objets des envois refuses ont ete supprimes : un objet par photo enregistree.
        assertThat(objets(id)).hasSize(5);
        assertThat(fileDeSuppression(id)).isEmpty();
    }

    @Test
    void dernierePlaceDisputeeUneSeuleReussite() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_PUBLIEE, VENDEUR);
        byte[] png = ImagesDeTest.png(16, 16);
        for (int i = 0; i < 4; i++) {
            photoService.ajouterPhoto(id, png, "image/png", VENDEUR);
        }

        int succes = envoyerSimultanement(id, 2);

        assertThat(succes).isEqualTo(1);
        assertThat(photosEnBase(id)).isEqualTo(5);
        assertThat(objets(id)).hasSize(5);
        assertThat(fileDeSuppression(id)).isEmpty();
        assertThat(statut(id)).isEqualTo(Annonce.STATUT_EN_ATTENTE);
    }
}
