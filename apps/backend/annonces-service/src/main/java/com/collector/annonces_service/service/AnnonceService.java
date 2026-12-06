package com.collector.annonces_service.service;

import com.collector.annonces_service.dto.AnnonceCreationRequest;
import com.collector.annonces_service.dto.AnnonceResponse;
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
     * Cree une annonce pour le vendeur authentifie.
     *
     * <p>Le statut (EN_ATTENTE) et le vendeur sont imposes ici, jamais lus depuis la requete :
     * l'annonce reste invisible du public jusqu'a sa moderation.
     *
     * @param vendeurId identifiant Keycloak du vendeur, issu du claim "sub" du JWT valide
     */
    @Transactional
    public AnnonceResponse creerAnnonce(AnnonceCreationRequest requete, String vendeurId) {
        if (!StringUtils.hasText(vendeurId)) {
            throw new IllegalArgumentException("Identifiant du vendeur absent");
        }
        Annonce annonce = new Annonce();
        annonce.setTitre(requete.titre().strip());
        annonce.setDescription(requete.description().strip());
        annonce.setPrix(requete.prix());
        annonce.setStatut(Annonce.STATUT_EN_ATTENTE);
        annonce.setVendeurId(vendeurId);
        return AnnonceResponse.depuis(annonceRepository.save(annonce));
    }
}
