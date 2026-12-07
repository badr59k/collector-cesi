package com.collector.annonces_service.service;

import com.collector.annonces_service.dto.AnnonceRequest;
import com.collector.annonces_service.dto.AnnonceResponse;
import com.collector.annonces_service.dto.ContactAnnonceResponse;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * Gestion des annonces.
 *
 * <p>Consultation publique du catalogue : seules les annonces PUBLIEE sont visibles.
 * Une annonce en attente, refusee ou inexistante est traitee de la meme facon (introuvable),
 * pour ne jamais reveler son existence.
 *
 * <p>Modification et suppression : reservees au proprietaire de l'annonce (claim "sub" du JWT).
 * Une annonce d'un autre vendeur ou sans proprietaire est traitee comme introuvable, quel que
 * soit le role de l'appelant.
 */
@Service
@Transactional(readOnly = true)
public class AnnonceService {

    private final AnnonceRepository annonceRepository;

    public AnnonceService(AnnonceRepository annonceRepository) {
        this.annonceRepository = annonceRepository;
    }

    /** Annonces publiees, dans un ordre stable (identifiant croissant). */
    public List<AnnonceResponse> listerAnnonces() {
        return annonceRepository.findByStatutOrderByIdAsc(Annonce.STATUT_PUBLIEE).stream()
                .map(AnnonceResponse::depuis)
                .toList();
    }

    /**
     * Detail d'une annonce publiee.
     *
     * @throws AnnonceIntrouvableException si l'annonce n'existe pas ou n'est pas publiee
     */
    public AnnonceResponse trouverAnnonce(long id) {
        return annonceRepository.findByIdAndStatut(id, Annonce.STATUT_PUBLIEE)
                .map(AnnonceResponse::depuis)
                .orElseThrow(() -> new AnnonceIntrouvableException(id));
    }

    /**
     * Etat d'une annonce pour messagerie-service (contrat interne), quel que soit son statut.
     * Reserve a la route interne, protegee par AccesInterneMessagerie : jamais exposee au public.
     *
     * @throws AnnonceIntrouvableException si l'annonce n'existe pas
     */
    public ContactAnnonceResponse lireContactInterne(long id) {
        return annonceRepository.findById(id)
                .map(ContactAnnonceResponse::depuis)
                .orElseThrow(() -> new AnnonceIntrouvableException(id));
    }

    /**
     * Annonces du vendeur authentifie, tous statuts confondus (EN_ATTENTE, PUBLIEE, REFUSEE),
     * les plus recentes d'abord. Filtre et tri sont faits par PostgreSQL ; les annonces des
     * autres vendeurs et les annonces historiques sans proprietaire ne sont jamais lues.
     *
     * @param vendeurId identifiant Keycloak du vendeur, issu du claim "sub" du JWT valide
     */
    public List<AnnonceResponse> listerMesAnnonces(String vendeurId) {
        exigerVendeur(vendeurId);
        return annonceRepository.findByVendeurIdOrderByIdDesc(vendeurId).stream()
                .map(AnnonceResponse::depuis)
                .toList();
    }

    /**
     * Cree une annonce pour le vendeur authentifie.
     *
     * <p>Le statut (EN_ATTENTE) et le vendeur sont imposes ici, jamais lus depuis la requete :
     * l'annonce reste invisible du public jusqu'a sa moderation.
     *
     * @param vendeurId identifiant Keycloak du vendeur, issu du claim "sub" du JWT valide
     */
    @Transactional
    public AnnonceResponse creerAnnonce(AnnonceRequest requete, String vendeurId) {
        exigerVendeur(vendeurId);
        Annonce annonce = new Annonce();
        appliquerSaisie(annonce, requete);
        annonce.setVendeurId(vendeurId);
        return AnnonceResponse.depuis(annonceRepository.save(annonce));
    }

    /**
     * Modifie titre, description et prix d'une annonce du vendeur. L'identifiant et le vendeur
     * sont conserves ; l'annonce repasse EN_ATTENTE pour une nouvelle moderation, meme si elle
     * etait publiee.
     *
     * @throws AnnonceIntrouvableException si l'annonce n'existe pas ou n'appartient pas au vendeur
     */
    @Transactional
    public AnnonceResponse modifierAnnonce(long id, AnnonceRequest requete, String vendeurId) {
        Annonce annonce = annonceDuVendeur(id, vendeurId);
        appliquerSaisie(annonce, requete);
        // Entite geree : les changements sont ecrits en base a la validation de la transaction.
        return AnnonceResponse.depuis(annonce);
    }

    /**
     * Supprime definitivement une annonce du vendeur.
     *
     * @throws AnnonceIntrouvableException si l'annonce n'existe pas ou n'appartient pas au vendeur
     */
    @Transactional
    public void supprimerAnnonce(long id, String vendeurId) {
        annonceRepository.delete(annonceDuVendeur(id, vendeurId));
    }

    private Annonce annonceDuVendeur(long id, String vendeurId) {
        exigerVendeur(vendeurId);
        return annonceRepository.findByIdAndVendeurId(id, vendeurId)
                .orElseThrow(() -> new AnnonceIntrouvableException(id));
    }

    /** Seuls les champs saisissables sont copies ; le statut est toujours impose par le serveur. */
    private static void appliquerSaisie(Annonce annonce, AnnonceRequest requete) {
        annonce.setTitre(requete.titre().strip());
        annonce.setDescription(requete.description().strip());
        annonce.setPrix(requete.prix());
        annonce.setStatut(Annonce.STATUT_EN_ATTENTE);
    }

    private static void exigerVendeur(String vendeurId) {
        if (!StringUtils.hasText(vendeurId)) {
            throw new IllegalArgumentException("Identifiant du vendeur absent");
        }
    }
}
