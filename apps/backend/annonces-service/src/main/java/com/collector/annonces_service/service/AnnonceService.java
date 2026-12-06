package com.collector.annonces_service.service;

import com.collector.annonces_service.dto.AnnonceResponse;
import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.repository.AnnonceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Consultation publique du catalogue : seules les annonces PUBLIEE sont visibles.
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
}
