package com.collector.annonces_service.controller;

import com.collector.annonces_service.dto.PhotoResponse;
import com.collector.annonces_service.image.FormatImage;
import com.collector.annonces_service.image.PhotoTropVolumineuseException;
import com.collector.annonces_service.image.ValidateurImage;
import com.collector.annonces_service.model.PhotoAnnonce;
import com.collector.annonces_service.service.Lecteur;
import com.collector.annonces_service.service.PhotoAnnonceService;
import com.collector.annonces_service.service.PhotoConsultable;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * Photos d'une annonce. Ajout et suppression : proprietaire (SELLER ou ADMIN, SecurityConfig).
 * Lecture : publique pour une annonce publiee, sinon proprietaire ou administrateur moderateur ;
 * les droits sont verifies par PhotoAnnonceService.
 */
@RestController
@RequestMapping("/api/annonces/{id:[0-9]{1,18}}/photos")
public class PhotoAnnonceController {

    private final PhotoAnnonceService photoService;

    public PhotoAnnonceController(PhotoAnnonceService photoService) {
        this.photoService = photoService;
    }

    /** Ajoute une photo (partie multipart "fichier"). Le nom du fichier fourni n'est jamais utilise. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public PhotoResponse ajouterPhoto(@PathVariable long id, @RequestPart("fichier") MultipartFile fichier,
                                      JwtAuthenticationToken authentification) throws IOException {
        if (fichier.getSize() > ValidateurImage.TAILLE_MAX) {
            throw new PhotoTropVolumineuseException();
        }
        return photoService.ajouterPhoto(id, fichier.getBytes(), fichier.getContentType(),
                authentification.getToken().getSubject());
    }

    /** Metadonnees des photos, dans l'ordre d'affichage ; aucune cle ni URL du stockage. */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public List<PhotoResponse> listerPhotos(@PathVariable long id, Authentication authentification) {
        return photoService.listerPhotos(id, Lecteur.depuis(authentification));
    }

    /**
     * Octets de l'image, lus dans le bucket prive par le backend.
     *
     * <ul>
     *   <li>annonce publiee : cache partage autorise mais revalide a chaque usage (no-cache + ETag),
     *       pour qu'une photo redevenue privee ne soit plus servie depuis un cache ;</li>
     *   <li>annonce non publiee : jamais conservee en cache (private, no-store).</li>
     * </ul>
     */
    @GetMapping("/{photoId:[0-9]{1,18}}/contenu")
    public ResponseEntity<Resource> lireContenu(@PathVariable long id, @PathVariable long photoId,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String siAucuneCorrespondance,
            Authentication authentification) {
        PhotoConsultable consultable = photoService.trouverPhoto(id, photoId, Lecteur.depuis(authentification));
        PhotoAnnonce photo = consultable.photo();
        if (!consultable.publique()) {
            return reponse(photo, CacheControl.noStore().cachePrivate(), null);
        }
        // La photo n'est jamais modifiee : son identifiant suffit comme ETag.
        String etag = "\"photo-" + photo.getId() + "\"";
        CacheControl cache = CacheControl.noCache().cachePublic();
        if (correspond(siAucuneCorrespondance, etag)) {
            // Droits verifies ci-dessus ; le stockage n'est pas sollicite.
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).cacheControl(cache).eTag(etag).build();
        }
        return reponse(photo, cache, etag);
    }

    /** Supprime la photo en base et dans le bucket ; l'annonce repasse EN_ATTENTE. */
    @DeleteMapping("/{photoId:[0-9]{1,18}}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void supprimerPhoto(@PathVariable long id, @PathVariable long photoId,
                               JwtAuthenticationToken authentification) {
        photoService.supprimerPhoto(id, photoId, authentification.getToken().getSubject());
    }

    private ResponseEntity<Resource> reponse(PhotoAnnonce photo, CacheControl cache, String etag) {
        String extension = FormatImage.depuisTypeMime(photo.getTypeMime()).map(FormatImage::extension).orElse("img");
        ResponseEntity.BodyBuilder reponse = ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(photo.getTypeMime()))
                .contentLength(photo.getTaille())
                .cacheControl(cache)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename("photo-" + photo.getId() + "." + extension).build().toString());
        if (etag != null) {
            reponse.eTag(etag);
        }
        // Le flux du stockage est ferme par Spring apres l'envoi de la reponse.
        return reponse.body(new InputStreamResource(photoService.ouvrirContenu(photo)));
    }

    /** If-None-Match : "*" ou liste d'ETag, en comparaison faible (prefixe W/ ignore). */
    private static boolean correspond(String siAucuneCorrespondance, String etag) {
        if (siAucuneCorrespondance == null) {
            return false;
        }
        return Arrays.stream(siAucuneCorrespondance.split(","))
                .map(String::trim)
                .map(valeur -> valeur.startsWith("W/") ? valeur.substring(2) : valeur)
                .anyMatch(valeur -> valeur.equals("*") || valeur.equals(etag));
    }
}
