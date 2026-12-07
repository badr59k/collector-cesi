package com.collector.annonces_service.controller;

import com.collector.annonces_service.PhotosIntegrationBase;
import com.collector.annonces_service.image.ImagesDeTest;
import com.collector.annonces_service.image.ValidateurImage;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.security.RoleCollector;
import com.collector.annonces_service.service.PurgeStockagePhotos;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Photos de bout en bout : securite, regles metier, PostgreSQL (Flyway V3, trigger, contraintes)
 * et stockage S3 isole, y compris pannes, compensation et purge.
 */
class PhotoAnnonceIntegrationTest extends PhotosIntegrationBase {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PurgeStockagePhotos purge;

    private static RequestPostProcessor en(String sub, RoleCollector role) {
        return jwt().jwt(j -> j.subject(sub)).authorities(role.autorite());
    }

    private ResultActions envoyer(long annonceId, byte[] contenu, String type, RequestPostProcessor qui)
            throws Exception {
        return mockMvc.perform(multipart("/api/annonces/" + annonceId + "/photos")
                .file(new MockMultipartFile("fichier", "photo-client.png", type, contenu))
                .with(qui));
    }

    /** Ajoute une photo PNG par le vendeur et renvoie son identifiant. */
    private long ajouterPng(long annonceId) throws Exception {
        String json = envoyer(annonceId, ImagesDeTest.png(64, 48), "image/png", en(VENDEUR, RoleCollector.SELLER))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    /** Publie l'annonce par la vraie moderation (administrateur distinct du vendeur). */
    private void approuver(long annonceId) throws Exception {
        mockMvc.perform(post("/api/admin/annonces/" + annonceId + "/approuver").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isOk());
    }

    private String contenu(long annonceId, long photoId) {
        return "/api/annonces/" + annonceId + "/photos/" + photoId + "/contenu";
    }

    // --- Ajout ---

    @Test
    void vendeurAjouteJpegPngEtWebp() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);

        String reponse = envoyer(id, ImagesDeTest.jpeg(320, 200), "image/jpeg", en(VENDEUR, RoleCollector.SELLER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ordre").value(1))
                .andExpect(jsonPath("$.typeMime").value("image/jpeg"))
                .andExpect(jsonPath("$.largeur").value(320))
                .andExpect(jsonPath("$.hauteur").value(200))
                .andReturn().getResponse().getContentAsString();
        envoyer(id, ImagesDeTest.png(64, 48), "image/png", en(VENDEUR, RoleCollector.SELLER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ordre").value(2));
        envoyer(id, ImagesDeTest.WEBP_SANS_PERTE, "image/webp", en(VENDEUR, RoleCollector.SELLER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ordre").value(3))
                .andExpect(jsonPath("$.typeMime").value("image/webp"));

        assertThat(photosEnBase(id)).isEqualTo(3);
        assertThat(objets(id)).hasSize(3);
        // Depots confirmes : aucune reservation restante.
        assertThat(fileDeSuppression(id)).isEmpty();
        // Ni cle interne ni nom de fichier client dans la reponse.
        objets(id).forEach(cle -> assertThat(reponse).doesNotContain(cle.substring(prefixe(id).length())));
        assertThat(reponse).doesNotContain("photo-client");
    }

    @Test
    void ajoutSurUneAnnoncePublieeLaRemetEnAttente() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_PUBLIEE, VENDEUR);

        ajouterPng(id);

        assertThat(statut(id)).isEqualTo(Annonce.STATUT_EN_ATTENTE);
        // Hors du catalogue public jusqu'a la nouvelle moderation.
        mockMvc.perform(get("/api/annonces/" + id)).andExpect(status().isNotFound());
    }

    @Test
    void sixiemePhotoRefusee() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        for (int i = 0; i < 5; i++) {
            ajouterPng(id);
        }

        envoyer(id, ImagesDeTest.png(8, 8), "image/png", en(VENDEUR, RoleCollector.SELLER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Limite de photos atteinte"));

        assertThat(photosEnBase(id)).isEqualTo(5);
        assertThat(objets(id)).hasSize(5);
    }

    @Test
    void positionLibereeReutilisee() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        ajouterPng(id);
        long deuxieme = ajouterPng(id);
        ajouterPng(id);
        mockMvc.perform(delete("/api/annonces/" + id + "/photos/" + deuxieme).with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isNoContent());

        envoyer(id, ImagesDeTest.png(8, 8), "image/png", en(VENDEUR, RoleCollector.SELLER))
                .andExpect(jsonPath("$.ordre").value(2));
        mockMvc.perform(get("/api/annonces/" + id + "/photos").with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(jsonPath("$[*].ordre").value(org.hamcrest.Matchers.contains(1, 2, 3)));
    }

    @Test
    void seulLeProprietaireAjouteDesPhotos() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        long historique = creerAnnonce(Annonce.STATUT_EN_ATTENTE, null);
        byte[] png = ImagesDeTest.png(8, 8);

        mockMvc.perform(multipart("/api/annonces/" + id + "/photos")
                        .file(new MockMultipartFile("fichier", "a.png", "image/png", png)))
                .andExpect(status().isUnauthorized());
        envoyer(id, png, "image/png", en(VENDEUR, RoleCollector.BUYER)).andExpect(status().isForbidden());
        envoyer(id, png, "image/png", en(AUTRE_VENDEUR, RoleCollector.SELLER)).andExpect(status().isNotFound());
        envoyer(id, png, "image/png", en(ADMIN, RoleCollector.ADMIN)).andExpect(status().isNotFound());
        envoyer(historique, png, "image/png", en(ADMIN, RoleCollector.ADMIN)).andExpect(status().isNotFound());
        envoyer(999_999_999_999L, png, "image/png", en(VENDEUR, RoleCollector.SELLER)).andExpect(status().isNotFound());

        assertThat(photosEnBase(id)).isZero();
        assertThat(stockage.cles()).isEmpty();
    }

    @Test
    void fichiersInvalidesRefusesSansRienStocker() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        byte[] jpeg = ImagesDeTest.jpeg(320, 200);
        byte[] corrompu = jpeg.clone();
        Arrays.fill(corrompu, 200, corrompu.length, (byte) 0xFF);

        envoyer(id, corrompu, "image/jpeg", en(VENDEUR, RoleCollector.SELLER))
                .andExpect(status().isUnprocessableContent());
        envoyer(id, ImagesDeTest.png(8, 8), "image/jpeg", en(VENDEUR, RoleCollector.SELLER))
                .andExpect(status().isUnsupportedMediaType());
        envoyer(id, "<svg onload=alert(1)>".getBytes(), "image/png", en(VENDEUR, RoleCollector.SELLER))
                .andExpect(status().isUnsupportedMediaType());
        envoyer(id, new byte[ValidateurImage.TAILLE_MAX + 1], "image/jpeg", en(VENDEUR, RoleCollector.SELLER))
                .andExpect(status().isContentTooLarge());

        assertThat(photosEnBase(id)).isZero();
        assertThat(stockage.cles()).isEmpty();
        assertThat(fileDeSuppression(id)).isEmpty();
    }

    // --- Pannes du stockage et compensation ---

    @Test
    void echecDuDepotSansTraceNiPhoto() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_PUBLIEE, VENDEUR);
        stockage.echecDepot(true);

        envoyer(id, ImagesDeTest.png(8, 8), "image/png", en(VENDEUR, RoleCollector.SELLER))
                .andExpect(status().isServiceUnavailable());

        assertThat(photosEnBase(id)).isZero();
        assertThat(fileDeSuppression(id)).isEmpty();
        // Rien n'a change : l'annonce reste publiee.
        assertThat(statut(id)).isEqualTo(Annonce.STATUT_PUBLIEE);
    }

    @Test
    void echecDEnregistrementApresDepotCompense() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        // L'annonce disparait pendant le depot : l'enregistrement en base echoue.
        stockage.apresDepot(cle -> annonceRepository.deleteById(id));

        envoyer(id, ImagesDeTest.png(8, 8), "image/png", en(VENDEUR, RoleCollector.SELLER))
                .andExpect(status().isNotFound());

        assertThat(objets(id)).isEmpty();
        assertThat(fileDeSuppression(id)).isEmpty();
    }

    @Test
    void compensationImpossibleRepriseParLaPurge() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        stockage.apresDepot(cle -> {
            annonceRepository.deleteById(id);
            stockage.echecSuppression(true);
        });

        envoyer(id, ImagesDeTest.png(8, 8), "image/png", en(VENDEUR, RoleCollector.SELLER))
                .andExpect(status().isNotFound());

        // L'objet reste, mais sa suppression est planifiee.
        assertThat(objets(id)).hasSize(1);
        assertThat(fileDeSuppression(id)).containsExactlyElementsOf(objets(id));

        stockage.echecSuppression(false);
        purge.purgerFile();

        assertThat(objets(id)).isEmpty();
        assertThat(fileDeSuppression(id)).isEmpty();
    }

    // --- Lecture et visibilite ---

    @Test
    void photosDUneAnnoncePublieeVisiblesDeTous() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        byte[] png = ImagesDeTest.png(64, 48);
        String json = envoyer(id, png, "image/png", en(VENDEUR, RoleCollector.SELLER))
                .andReturn().getResponse().getContentAsString();
        long photo = ((Number) JsonPath.read(json, "$.id")).longValue();
        approuver(id);

        mockMvc.perform(get("/api/annonces/" + id + "/photos"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(photo))
                .andExpect(jsonPath("$[0].contenu").value(contenu(id, photo)));
        mockMvc.perform(get(contenu(id, photo)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("Cache-Control", containsString("no-cache")))
                .andExpect(header().string("ETag", "\"photo-" + photo + "\""))
                .andExpect(content().bytes(png));
        mockMvc.perform(get(contenu(id, photo)).header("If-None-Match", "\"photo-" + photo + "\""))
                .andExpect(status().isNotModified());
    }

    @Test
    void photosRedeviennentPriveesQuandLAnnonceRepasseEnAttente() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        long photo = ajouterPng(id);
        approuver(id);
        mockMvc.perform(get(contenu(id, photo))).andExpect(status().isOk());

        ajouterPng(id);

        mockMvc.perform(get("/api/annonces/" + id + "/photos")).andExpect(status().isNotFound());
        // Meme avec un ETag deja connu : aucune reponse 304 pour une photo devenue privee.
        mockMvc.perform(get(contenu(id, photo)).header("If-None-Match", "\"photo-" + photo + "\""))
                .andExpect(status().isNotFound());
    }

    @Test
    void photosEnAttenteVisiblesDuProprietaireEtDuModerateurSeulement() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        long photo = ajouterPng(id);

        mockMvc.perform(get(contenu(id, photo)).with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().doesNotExist("ETag"));
        mockMvc.perform(get("/api/annonces/" + id + "/photos").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(get(contenu(id, photo)).with(en(ADMIN, RoleCollector.ADMIN))).andExpect(status().isOk());
        mockMvc.perform(get(contenu(id, photo))).andExpect(status().isNotFound());
        mockMvc.perform(get(contenu(id, photo)).with(en(AUTRE_VENDEUR, RoleCollector.BUYER)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(contenu(id, photo)).with(en(AUTRE_VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isNotFound());
    }

    @Test
    void photosDUneAnnonceRefuseeCacheesMemeAuModerateur() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        long photo = ajouterPng(id);
        mockMvc.perform(post("/api/admin/annonces/" + id + "/refuser").with(en(ADMIN, RoleCollector.ADMIN)))
                .andExpect(status().isOk());

        mockMvc.perform(get(contenu(id, photo)).with(en(ADMIN, RoleCollector.ADMIN))).andExpect(status().isNotFound());
        mockMvc.perform(get(contenu(id, photo)).with(en(VENDEUR, RoleCollector.SELLER))).andExpect(status().isOk());
    }

    @Test
    void photoDUneAutreAnnonceInaccessible() throws Exception {
        long privee = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        long photoPrivee = ajouterPng(privee);
        long publiee = creerAnnonce(Annonce.STATUT_EN_ATTENTE, AUTRE_VENDEUR);
        approuver(publiee);

        // Photo privee demandee sous l'identifiant d'une annonce publique.
        mockMvc.perform(get(contenu(publiee, photoPrivee))).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/annonces/" + publiee + "/photos/" + photoPrivee)
                .with(en(AUTRE_VENDEUR, RoleCollector.SELLER))).andExpect(status().isNotFound());
        assertThat(photosEnBase(privee)).isEqualTo(1);
    }

    // --- Suppression ---

    @Test
    void proprietaireSupprimeLaPhotoEnBaseEtDansLeBucket() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        long photo = ajouterPng(id);
        approuver(id);

        mockMvc.perform(delete("/api/annonces/" + id + "/photos/" + photo).with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isNoContent());

        assertThat(photosEnBase(id)).isZero();
        assertThat(objets(id)).isEmpty();
        assertThat(fileDeSuppression(id)).isEmpty();
        assertThat(statut(id)).isEqualTo(Annonce.STATUT_EN_ATTENTE);
    }

    @Test
    void suppressionRefuseeAuxAutres() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        long photo = ajouterPng(id);
        String route = "/api/annonces/" + id + "/photos/" + photo;

        mockMvc.perform(delete(route)).andExpect(status().isUnauthorized());
        mockMvc.perform(delete(route).with(en(VENDEUR, RoleCollector.BUYER))).andExpect(status().isForbidden());
        mockMvc.perform(delete(route).with(en(AUTRE_VENDEUR, RoleCollector.SELLER))).andExpect(status().isNotFound());
        mockMvc.perform(delete(route).with(en(ADMIN, RoleCollector.ADMIN))).andExpect(status().isNotFound());

        assertThat(photosEnBase(id)).isEqualTo(1);
        assertThat(objets(id)).hasSize(1);
    }

    @Test
    void stockageEnPanneALaSuppressionRepriseParLaPurge() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        long photo = ajouterPng(id);
        stockage.echecSuppression(true);

        mockMvc.perform(delete("/api/annonces/" + id + "/photos/" + photo).with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isNoContent());

        assertThat(photosEnBase(id)).isZero();
        assertThat(objets(id)).hasSize(1);
        assertThat(fileDeSuppression(id)).hasSize(1);

        stockage.echecSuppression(false);
        purge.purgerFile();

        assertThat(objets(id)).isEmpty();
        assertThat(fileDeSuppression(id)).isEmpty();
    }

    @Test
    void suppressionDeLAnnonceNettoieSesObjets() throws Exception {
        long id = creerAnnonce(Annonce.STATUT_EN_ATTENTE, VENDEUR);
        ajouterPng(id);
        ajouterPng(id);

        mockMvc.perform(delete("/api/annonces/" + id).with(en(VENDEUR, RoleCollector.SELLER)))
                .andExpect(status().isNoContent());

        // Cascade SQL et trigger : photos supprimees, objets planifies dans la meme transaction.
        assertThat(photosEnBase(id)).isZero();
        assertThat(fileDeSuppression(id)).containsExactlyInAnyOrderElementsOf(objets(id)).hasSize(2);

        purge.purgerFile();

        assertThat(objets(id)).isEmpty();
        assertThat(fileDeSuppression(id)).isEmpty();
    }
}
