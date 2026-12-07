package com.collector.annonces_service.service;

import com.collector.annonces_service.image.ImageValidee;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.model.PhotoAnnonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import com.collector.annonces_service.repository.ObjetsASupprimerRepository;
import com.collector.annonces_service.repository.PhotoAnnonceRepository;
import com.collector.annonces_service.stockage.StockageIndisponibleException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

/**
 * Transactions PostgreSQL courtes des photos. Aucun appel au stockage objet n'a lieu ici :
 * PhotoAnnonceService les enchaine avec le stockage et gere les echecs partiels.
 */
@Service
public class PhotoAnnonceTransactions {

    /** Duree maximale d'un depot : au-dela, un objet reserve mais non enregistre est purge. */
    static final Duration DELAI_RESERVATION = Duration.ofMinutes(15);

    private final AnnonceRepository annonceRepository;
    private final PhotoAnnonceRepository photoRepository;
    private final ObjetsASupprimerRepository objetsASupprimer;

    public PhotoAnnonceTransactions(AnnonceRepository annonceRepository, PhotoAnnonceRepository photoRepository,
                                    ObjetsASupprimerRepository objetsASupprimer) {
        this.annonceRepository = annonceRepository;
        this.photoRepository = photoRepository;
        this.objetsASupprimer = objetsASupprimer;
    }

    /**
     * Controle rapide avant de lire et d'envoyer le fichier. La garantie definitive est donnee
     * par {@link #enregistrer}, sous verrou.
     */
    @Transactional(readOnly = true)
    public void verifierAjoutPossible(long annonceId, String vendeurId) {
        annonceRepository.findByIdAndVendeurId(annonceId, vendeurId)
                .orElseThrow(() -> new AnnonceIntrouvableException(annonceId));
        if (photoRepository.countByAnnonceId(annonceId) >= PhotoAnnonce.MAXIMUM_PAR_ANNONCE) {
            throw new LimitePhotosAtteinteException(annonceId);
        }
    }

    /** Reserve la cle avant le depot : un depot interrompu sera purge a l'expiration. */
    @Transactional
    public void reserver(String cle) {
        objetsASupprimer.reserver(cle, DELAI_RESERVATION);
    }

    /**
     * Enregistre la photo deposee. L'annonce est verrouillee : les ajouts concurrents, sur toutes
     * les instances, sont traites l'un apres l'autre. La contrainte (annonce_id, ordre) avec un
     * ordre de 1 a 5 garantit en plus qu'aucune 6e photo ne peut exister en base.
     *
     * @throws AnnonceIntrouvableException   annonce absente ou d'un autre vendeur
     * @throws LimitePhotosAtteinteException l'annonce a deja 5 photos
     * @throws StockageIndisponibleException la reservation du depot a expire
     */
    @Transactional
    public PhotoAnnonce enregistrer(long annonceId, String vendeurId, String cle, ImageValidee image) {
        Annonce annonce = annonceRepository.verrouillerAnnonceDuVendeur(annonceId, vendeurId)
                .orElseThrow(() -> new AnnonceIntrouvableException(annonceId));
        short ordre = premierePositionLibre(annonceId);
        PhotoAnnonce photo = photoRepository.saveAndFlush(new PhotoAnnonce(annonceId, cle,
                image.format().typeMime(), image.taille(), image.largeur(), image.hauteur(), ordre));
        // Depot confirme : la reservation est levee dans la meme transaction. Si le depot a dure
        // plus que la reservation, la purge a pu prendre la cle et supprimer l'objet : refus, la
        // transaction est annulee et l'appelant compense.
        if (!objetsASupprimer.leverReservation(cle)) {
            throw new StockageIndisponibleException("Reservation du depot expiree");
        }
        remettreEnAttente(annonce);
        return photo;
    }

    /** Compensation d'un depot dont l'enregistrement a echoue : purge immediate de l'objet. */
    @Transactional
    public void planifierSuppression(String cle) {
        objetsASupprimer.planifierMaintenant(cle);
    }

    /** Retire une cle de la file apres la suppression effective de l'objet. */
    @Transactional
    public void retirerDeLaFile(String cle) {
        objetsASupprimer.retirer(cle);
    }

    /**
     * Supprime la photo d'une annonce du vendeur. Le trigger de la migration V3 planifie la
     * suppression de l'objet dans la meme transaction.
     *
     * @return la cle de l'objet a supprimer du stockage
     */
    @Transactional
    public String supprimer(long annonceId, long photoId, String vendeurId) {
        Annonce annonce = annonceRepository.verrouillerAnnonceDuVendeur(annonceId, vendeurId)
                .orElseThrow(() -> new AnnonceIntrouvableException(annonceId));
        PhotoAnnonce photo = photoRepository.findByIdAndAnnonceId(photoId, annonceId)
                .orElseThrow(() -> new PhotoIntrouvableException(photoId));
        photoRepository.delete(photo);
        photoRepository.flush();
        remettreEnAttente(annonce);
        return photo.getCleObjet();
    }

    private short premierePositionLibre(long annonceId) {
        Set<Short> occupees = new HashSet<>(photoRepository.ordresOccupes(annonceId));
        for (short ordre = 1; ordre <= PhotoAnnonce.MAXIMUM_PAR_ANNONCE; ordre++) {
            if (!occupees.contains(ordre)) {
                return ordre;
            }
        }
        throw new LimitePhotosAtteinteException(annonceId);
    }

    /**
     * Toute modification des photos repasse l'annonce EN_ATTENTE, comme une modification du texte :
     * une photo ne peut pas etre publiee sans moderation.
     */
    private static void remettreEnAttente(Annonce annonce) {
        if (!Annonce.STATUT_EN_ATTENTE.equals(annonce.getStatut())) {
            annonce.setStatut(Annonce.STATUT_EN_ATTENTE);
        }
    }
}
