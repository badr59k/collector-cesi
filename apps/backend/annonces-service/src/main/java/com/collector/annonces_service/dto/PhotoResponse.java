package com.collector.annonces_service.dto;

import com.collector.annonces_service.model.PhotoAnnonce;

/**
 * Metadonnees publiques d'une photo. Ni la cle interne de l'objet ni une URL du stockage ne
 * sont exposees : le contenu se lit uniquement par l'API, qui controle les droits.
 *
 * @param contenu chemin de l'API qui renvoie les octets de l'image
 */
public record PhotoResponse(Long id, Long annonceId, int ordre, String typeMime, int taille,
                            int largeur, int hauteur, String contenu) {

    public static PhotoResponse depuis(PhotoAnnonce photo) {
        return new PhotoResponse(photo.getId(), photo.getAnnonceId(), photo.getOrdre(), photo.getTypeMime(),
                photo.getTaille(), photo.getLargeur(), photo.getHauteur(),
                "/api/annonces/" + photo.getAnnonceId() + "/photos/" + photo.getId() + "/contenu");
    }
}
