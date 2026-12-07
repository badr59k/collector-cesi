package com.collector.annonces_service.service;

import com.collector.annonces_service.model.PhotoAnnonce;

/**
 * Photo dont la lecture est autorisee pour l'appelant.
 *
 * @param photo    metadonnees
 * @param publique vrai si l'annonce est publiee (mise en cache partagee possible)
 */
public record PhotoConsultable(PhotoAnnonce photo, boolean publique) {
}
