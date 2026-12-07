package com.collector.messagerie_service.annonce;

import java.util.Optional;

/**
 * Port metier : etat d'une annonce, lu aupres d'annonces-service (proprietaire des annonces).
 *
 * <p>La messagerie n'accede jamais a la base des annonces. Le vendeur d'une conversation est
 * toujours celui renvoye ici, jamais une valeur fournie par le client.
 */
public interface ResolveurAnnonce {

    /**
     * @return l'etat de l'annonce, ou vide si elle n'existe pas (ou plus)
     * @throws AnnoncesIndisponiblesException si annonces-service ne peut pas repondre de facon fiable
     *         (panne, delai depasse, authentification refusee, reponse invalide) : echec ferme
     */
    Optional<AnnonceContact> resoudre(long annonceId);
}
