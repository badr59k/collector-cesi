package com.collector.annonces_service.service;

import com.collector.annonces_service.dto.AnnonceResponse;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * Moderation des annonces par un administrateur (role verifie dans SecurityConfig).
 *
 * <p>Seules les transitions EN_ATTENTE -> PUBLIEE et EN_ATTENTE -> REFUSEE existent. Le statut
 * cible est fixe par le serveur selon la decision, jamais lu dans la requete. La decision est
 * appliquee par un UPDATE conditionnel ({@link AnnonceRepository#changerStatutSiModerable}) :
 * deux decisions concurrentes ne peuvent pas reussir toutes les deux.
 *
 * <p>Le vendeur de l'annonce n'est jamais modifie : une annonce historique sans vendeur
 * reste sans proprietaire apres moderation.
 */
@Service
@Transactional(readOnly = true)
public class ModerationAnnonceService {

    private final AnnonceRepository annonceRepository;

    public ModerationAnnonceService(AnnonceRepository annonceRepository) {
        this.annonceRepository = annonceRepository;
    }

    /** Annonces en attente de moderation, filtrees et triees par identifiant par PostgreSQL. */
    public List<AnnonceResponse> listerEnAttente() {
        return annonceRepository.findByStatutOrderByIdAsc(Annonce.STATUT_EN_ATTENTE).stream()
                .map(AnnonceResponse::depuis)
                .toList();
    }

    /** Publie une annonce en attente ; elle devient visible dans le catalogue public. */
    @Transactional
    public AnnonceResponse approuver(long id, String moderateurId) {
        return decider(id, Annonce.STATUT_PUBLIEE, moderateurId);
    }

    /** Refuse une annonce en attente ; elle reste invisible du public. */
    @Transactional
    public AnnonceResponse refuser(long id, String moderateurId) {
        return decider(id, Annonce.STATUT_REFUSEE, moderateurId);
    }

    /**
     * @throws AnnonceIntrouvableException        si l'annonce n'existe pas (404)
     * @throws AutoModerationInterditeException   si le moderateur en est le vendeur (403)
     * @throws TransitionStatutInterditeException si elle n'est plus en attente (409)
     */
    private AnnonceResponse decider(long id, String nouveauStatut, String moderateurId) {
        if (!StringUtils.hasText(moderateurId)) {
            throw new IllegalArgumentException("Identifiant du moderateur absent");
        }
        int modifiees = annonceRepository.changerStatutSiModerable(
                id, Annonce.STATUT_EN_ATTENTE, nouveauStatut, moderateurId);
        // Relecture apres l'UPDATE (contexte de persistance vide) : etat reellement en base.
        Annonce annonce = annonceRepository.findById(id)
                .orElseThrow(() -> new AnnonceIntrouvableException(id));
        if (modifiees == 1) {
            return AnnonceResponse.depuis(annonce);
        }
        if (moderateurId.equals(annonce.getVendeurId())) {
            throw new AutoModerationInterditeException(id);
        }
        throw new TransitionStatutInterditeException(id);
    }
}
