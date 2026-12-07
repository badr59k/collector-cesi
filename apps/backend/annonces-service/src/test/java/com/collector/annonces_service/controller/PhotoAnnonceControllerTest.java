package com.collector.annonces_service.controller;

import com.collector.annonces_service.config.SecurityConfig;
import com.collector.annonces_service.dto.PhotoResponse;
import com.collector.annonces_service.image.FormatPhotoNonAccepteException;
import com.collector.annonces_service.image.PhotoInvalideException;
import com.collector.annonces_service.image.ValidateurImage;
import com.collector.annonces_service.model.PhotoAnnonce;
import com.collector.annonces_service.security.RoleCollector;
import com.collector.annonces_service.service.AnnonceIntrouvableException;
import com.collector.annonces_service.service.Lecteur;
import com.collector.annonces_service.service.LimitePhotosAtteinteException;
import com.collector.annonces_service.service.PhotoAnnonceService;
import com.collector.annonces_service.service.PhotoConsultable;
import com.collector.annonces_service.service.PhotoIntrouvableException;
import com.collector.annonces_service.stockage.StockageIndisponibleException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.io.ByteArrayInputStream;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Routes photos a travers la vraie chaine de securite : roles, identite du vendeur, en-tetes de
 * cache et traduction des erreurs. Le service est simule ; la base et le stockage sont couverts
 * par PhotoAnnonceIntegrationTest.
 */
@WebMvcTest(PhotoAnnonceController.class)
@Import(SecurityConfig.class)
class PhotoAnnonceControllerTest {

    private static final String VENDEUR = "6f1c2d3e-0000-4000-8000-00000000abcd";
    private static final byte[] OCTETS = {(byte) 0x89, 'P', 'N', 'G'};
    private static final PhotoResponse PHOTO = new PhotoResponse(
            11L, 7L, 1, "image/png", 4, 64, 48, "/api/annonces/7/photos/11/contenu");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PhotoAnnonceService photoService;

    private static RequestPostProcessor en(RoleCollector role) {
        return jwt().jwt(j -> j.subject(VENDEUR)).authorities(role.autorite());
    }

    private static MockMultipartHttpServletRequestBuilder envoi(byte[] contenu) {
        return multipart("/api/annonces/7/photos").file(new MockMultipartFile("fichier", "../../etc/passwd.png",
                "image/png", contenu));
    }

    private static PhotoConsultable consultable(boolean publique) {
        PhotoAnnonce photo = new PhotoAnnonce(7L, "annonces/7/secret.png", "image/png", 4, 64, 48, (short) 1);
        ReflectionTestUtils.setField(photo, "id", 11L);
        return new PhotoConsultable(photo, publique);
    }

    // --- Ajout ---

    @Test
    void ajoutSansJetonRefuseAvec401() throws Exception {
        mockMvc.perform(envoi(OCTETS)).andExpect(status().isUnauthorized());

        verifyNoInteractions(photoService);
    }

    @Test
    void ajoutParAcheteurRefuseAvec403() throws Exception {
        mockMvc.perform(envoi(OCTETS).with(en(RoleCollector.BUYER))).andExpect(status().isForbidden());

        verifyNoInteractions(photoService);
    }

    @Test
    void ajoutParLeVendeurAvecSonSub() throws Exception {
        when(photoService.ajouterPhoto(7L, OCTETS, "image/png", VENDEUR)).thenReturn(PHOTO);

        mockMvc.perform(envoi(OCTETS).with(en(RoleCollector.SELLER)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(11))
                .andExpect(jsonPath("$.ordre").value(1))
                .andExpect(jsonPath("$.contenu").value("/api/annonces/7/photos/11/contenu"))
                // Ni cle interne, ni URL du stockage, ni nom de fichier fourni.
                .andExpect(content().string(not(containsString("cle"))))
                .andExpect(content().string(not(containsString("minio"))))
                .andExpect(content().string(not(containsString("passwd"))));

        verify(photoService).ajouterPhoto(7L, OCTETS, "image/png", VENDEUR);
    }

    @Test
    void ajoutParUnAdministrateurAutorise() throws Exception {
        when(photoService.ajouterPhoto(anyLong(), any(), anyString(), anyString())).thenReturn(PHOTO);

        mockMvc.perform(envoi(OCTETS).with(en(RoleCollector.ADMIN))).andExpect(status().isCreated());
    }

    @Test
    void fichierDePlusDe5MoRefuseAvec413() throws Exception {
        mockMvc.perform(envoi(new byte[ValidateurImage.TAILLE_MAX + 1]).with(en(RoleCollector.SELLER)))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.title").value("Photo trop volumineuse"));

        verifyNoInteractions(photoService);
    }

    @Test
    void partieFichierManquanteRefuseeAvec400() throws Exception {
        mockMvc.perform(multipart("/api/annonces/7/photos")
                        .file(new MockMultipartFile("autre", "a.png", "image/png", OCTETS))
                        .with(en(RoleCollector.SELLER)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(photoService);
    }

    @Test
    void erreursDuServiceTraduites() throws Exception {
        when(photoService.ajouterPhoto(anyLong(), any(), anyString(), anyString()))
                .thenThrow(new FormatPhotoNonAccepteException("Formats acceptes : JPEG, PNG ou WebP."))
                .thenThrow(new PhotoInvalideException("Image corrompue ou illisible."))
                .thenThrow(new LimitePhotosAtteinteException(7L))
                .thenThrow(new AnnonceIntrouvableException(7L))
                .thenThrow(new StockageIndisponibleException("Depot impossible"));

        mockMvc.perform(envoi(OCTETS).with(en(RoleCollector.SELLER)))
                .andExpect(status().isUnsupportedMediaType());
        mockMvc.perform(envoi(OCTETS).with(en(RoleCollector.SELLER)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Image corrompue ou illisible."));
        mockMvc.perform(envoi(OCTETS).with(en(RoleCollector.SELLER)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Limite de photos atteinte"));
        mockMvc.perform(envoi(OCTETS).with(en(RoleCollector.SELLER)))
                .andExpect(status().isNotFound());
        mockMvc.perform(envoi(OCTETS).with(en(RoleCollector.SELLER)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(not(containsString("minio"))));
    }

    // --- Lecture ---

    @Test
    void listePubliqueSansJeton() throws Exception {
        when(photoService.listerPhotos(7L, Lecteur.anonyme())).thenReturn(List.of(PHOTO));

        mockMvc.perform(get("/api/annonces/7/photos"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(11));
    }

    @Test
    void listeAvecJetonTransmetLesDroitsDuLecteur() throws Exception {
        when(photoService.listerPhotos(7L, new Lecteur(VENDEUR, true, true))).thenReturn(List.of());

        mockMvc.perform(get("/api/annonces/7/photos").with(en(RoleCollector.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test
    void contenuPublicRevalideAChaqueUsage() throws Exception {
        when(photoService.trouverPhoto(7L, 11L, Lecteur.anonyme())).thenReturn(consultable(true));
        when(photoService.ouvrirContenu(any())).thenReturn(new ByteArrayInputStream(OCTETS));

        mockMvc.perform(get("/api/annonces/7/photos/11/contenu"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(OCTETS))
                .andExpect(header().string("Cache-Control", containsString("no-cache")))
                .andExpect(header().string("Cache-Control", containsString("public")))
                .andExpect(header().string("ETag", "\"photo-11\""))
                .andExpect(header().string("Content-Disposition", containsString("photo-11.png")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test
    void contenuPublicNonModifieSansLectureDuStockage() throws Exception {
        when(photoService.trouverPhoto(7L, 11L, Lecteur.anonyme())).thenReturn(consultable(true));

        mockMvc.perform(get("/api/annonces/7/photos/11/contenu").header("If-None-Match", "W/\"photo-11\""))
                .andExpect(status().isNotModified())
                .andExpect(header().string("ETag", "\"photo-11\""));

        verify(photoService, never()).ouvrirContenu(any());
    }

    @Test
    void contenuPriveJamaisMisEnCache() throws Exception {
        when(photoService.trouverPhoto(eq(7L), eq(11L), any())).thenReturn(consultable(false));
        when(photoService.ouvrirContenu(any())).thenReturn(new ByteArrayInputStream(OCTETS));

        mockMvc.perform(get("/api/annonces/7/photos/11/contenu").with(en(RoleCollector.SELLER))
                        .header("If-None-Match", "\"photo-11\""))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("Cache-Control", containsString("private")))
                .andExpect(header().doesNotExist("ETag"))
                .andExpect(content().bytes(OCTETS));
    }

    @Test
    void photoIntrouvableOuNonVisibleRenvoie404() throws Exception {
        when(photoService.trouverPhoto(anyLong(), anyLong(), any()))
                .thenThrow(new PhotoIntrouvableException(12L))
                .thenThrow(new AnnonceIntrouvableException(7L));

        mockMvc.perform(get("/api/annonces/7/photos/12/contenu"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Photo introuvable"));
        mockMvc.perform(get("/api/annonces/7/photos/12/contenu"))
                .andExpect(status().isNotFound());
    }

    // --- Suppression ---

    @Test
    void suppressionParLeVendeurAvec204() throws Exception {
        mockMvc.perform(delete("/api/annonces/7/photos/11").with(en(RoleCollector.SELLER)))
                .andExpect(status().isNoContent());

        verify(photoService).supprimerPhoto(7L, 11L, VENDEUR);
    }

    @Test
    void suppressionSansJetonOuParAcheteurRefusee() throws Exception {
        mockMvc.perform(delete("/api/annonces/7/photos/11")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/annonces/7/photos/11").with(en(RoleCollector.BUYER)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(photoService);
    }

    // --- Perimetre ---

    @Test
    void routesHorsPerimetreFermees() throws Exception {
        mockMvc.perform(delete("/api/annonces/7/photos").with(en(RoleCollector.SELLER))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/annonces/7/photos/11").with(en(RoleCollector.SELLER))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/annonces/abc/photos")).andExpect(status().isUnauthorized());
        mockMvc.perform(multipart("/api/annonces/7/photos/11").file(new MockMultipartFile("fichier", OCTETS))
                .with(en(RoleCollector.SELLER))).andExpect(status().isForbidden());

        verifyNoInteractions(photoService);
    }
}
