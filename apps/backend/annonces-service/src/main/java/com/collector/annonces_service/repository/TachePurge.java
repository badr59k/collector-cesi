package com.collector.annonces_service.repository;

/**
 * Cle prise par une instance pour suppression dans le bucket.
 *
 * @param cle   cle de l'objet
 * @param prise numero de prise (colonne tentatives apres la prise). Il sert de jeton : seule
 *              l'instance qui detient la derniere prise peut confirmer ou reporter la cle.
 */
public record TachePurge(String cle, int prise) {
}
