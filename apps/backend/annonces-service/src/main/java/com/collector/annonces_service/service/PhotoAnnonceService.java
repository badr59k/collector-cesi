package com.collector.annonces_service.service;

import com.collector.annonces_service.dto.PhotoResponse;
import com.collector.annonces_service.image.FormatImage;
import com.collector.annonces_service.image.ImageValidee;
import com.collector.annonces_service.image.ValidateurImage;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.model.PhotoAnnonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import com.collector.annonces_service.repository.PhotoAnnonceRepository;
import com.collector.annonces_service.stockage.ObjetIntrouvableException;
import com.collector.annonces_service.stockage.StockageIndisponibleException;
import com.collector.annonces_service.stockage.StockagePhotos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.InputStream;
import java.util.List;
import java.util.UUID;

/**
 * Photos des annonces : PostgreSQL pour les metadonnees, bucket prive S3 (MinIO) pour le contenu.
 *
 * <p>Il n'existe pas de transaction commune a PostgreSQL et au stockage. Ajout d'une photo :
 * <ol>
 *   <li>controle du proprietaire et de la limite, puis verification complete de l'image ;</li>
 *   <li>reservation de la cle (si le Pod s'arrete en cours de route, l'objet sera purge) ;</li>
 *   <li>depot de l'objet dans le bucket ;</li>
 *   <li>enregistrement sous verrou de l'annonce, qui leve la reservation dans la meme transaction.</li>
 * </ol>
 * Si l'enregistrement echoue, l'objet depose est supprime (compensation), immediatement ou par
 * la purge periodique.
 */
@Service
public class PhotoAnnonceService {

    private static final Logger LOG = LoggerFactory.getLogger(PhotoAnnonceService.class);

    private final AnnonceRepository annonceRepository;
    private final PhotoAnnonceRepository photoRepository;
    private final PhotoAnnonceTransactions transactions;
    private final PurgeStockagePhotos purge;
    private final StockagePhotos stockage;
    private final ValidateurImage validateur;

    public PhotoAnnonceService(AnnonceRepository annonceRepository, PhotoAnnonceRepository photoRepository,
                               PhotoAnnonceTransactions transactions, PurgeStockagePhotos purge,
                               StockagePhotos stockage, ValidateurImage validateur) {
        this.annonceRepository = annonceRepository;
        this.photoRepository = photoRepository;
        this.transactions = transactions;
        this.purge = purge;
        this.stockage = stockage;
        this.validateur = validateur;
    }

    /**
     * Ajoute une photo a une annonce du vendeur. Une annonce publiee ou refusee repasse EN_ATTENTE.
     *
     * @param typeDeclare Content-Type de la partie multipart (compare au contenu reel)
     * @param vendeurId   claim "sub" du JWT
     */
    public PhotoResponse ajouterPhoto(long annonceId, byte[] contenu, String typeDeclare, String vendeurId) {
        exigerVendeur(vendeurId);
        if (!stockage.disponible()) {
            throw new StockageIndisponibleException("Stockage des photos non configure");
        }
        transactions.verifierAjoutPossible(annonceId, vendeurId);
        ImageValidee image = validateur.valider(contenu, typeDeclare);
        String cle = nouvelleCle(annonceId, image.format());

        transactions.reserver(cle);
        try {
            stockage.deposer(cle, image.contenu(), image.format().typeMime());
        } catch (RuntimeException e) {
            // Un depot interrompu a pu laisser un objet : suppression tentee, sinon purge a l'expiration.
            purge.purgerMaintenant(cle);
            throw e;
        }
        try {
            return PhotoResponse.depuis(transactions.enregistrer(annonceId, vendeurId, cle, image));
        } catch (RuntimeException e) {
            compenser(cle);
            throw e;
        }
    }

    /** Metadonnees des photos d'une annonce visible par le lecteur, dans l'ordre d'affichage. */
    public List<PhotoResponse> listerPhotos(long annonceId, Lecteur lecteur) {
        annonceVisible(annonceId, lecteur);
        return photoRepository.findByAnnonceIdOrderByOrdreAsc(annonceId).stream()
                .map(PhotoResponse::depuis)
                .toList();
    }

    /**
     * Photo consultable par le lecteur. Une photo d'une autre annonce, ou d'une annonce non
     * visible, donne la meme reponse qu'une photo inexistante.
     */
    public PhotoConsultable trouverPhoto(long annonceId, long photoId, Lecteur lecteur) {
        Annonce annonce = annonceVisible(annonceId, lecteur);
        PhotoAnnonce photo = photoRepository.findByIdAndAnnonceId(photoId, annonceId)
                .orElseThrow(() -> new PhotoIntrouvableException(photoId));
        return new PhotoConsultable(photo, Annonce.STATUT_PUBLIEE.equals(annonce.getStatut()));
    }

    /** Ouvre le contenu d'une photo deja autorisee ; le flux doit etre ferme par l'appelant. */
    public InputStream ouvrirContenu(PhotoAnnonce photo) {
        try {
            return stockage.lire(photo.getCleObjet());
        } catch (ObjetIntrouvableException e) {
            LOG.error("Objet absent du stockage pour la photo {}", photo.getId());
            throw new PhotoIntrouvableException(photo.getId());
        }
    }

    /**
     * Supprime une photo d'une annonce du vendeur : ligne en base puis objet du bucket. Si le
     * stockage ne repond pas, la suppression de l'objet est reprise par la purge periodique.
     */
    public void supprimerPhoto(long annonceId, long photoId, String vendeurId) {
        exigerVendeur(vendeurId);
        String cle = transactions.supprimer(annonceId, photoId, vendeurId);
        purge.purgerMaintenant(cle);
    }

    private Annonce annonceVisible(long annonceId, Lecteur lecteur) {
        Annonce annonce = annonceRepository.findById(annonceId)
                .orElseThrow(() -> new AnnonceIntrouvableException(annonceId));
        if (!lecteur.peutVoir(annonce)) {
            // Meme reponse qu'une annonce inexistante : l'existence n'est pas revelee.
            throw new AnnonceIntrouvableException(annonceId);
        }
        return annonce;
    }

    private void compenser(String cle) {
        try {
            transactions.planifierSuppression(cle);
        } catch (RuntimeException e) {
            // La reservation, deja enregistree, garantit une purge a son expiration.
            LOG.warn("Compensation de l'objet {} reportee : {}", cle, e.getClass().getSimpleName());
        }
        purge.purgerMaintenant(cle);
    }

    /** Cle imprevisible, sans aucune donnee fournie par le client (nom de fichier ignore). */
    private static String nouvelleCle(long annonceId, FormatImage format) {
        return "annonces/" + annonceId + "/" + UUID.randomUUID() + "." + format.extension();
    }

    private static void exigerVendeur(String vendeurId) {
        if (!StringUtils.hasText(vendeurId)) {
            throw new IllegalArgumentException("Identifiant du vendeur absent");
        }
    }
}
