package com.collector.messagerie_service.dto;

import org.springframework.data.domain.Page;

import java.util.List;
import java.util.function.Function;

/**
 * Page de resultats bornee. Contrat stable, independant de l'objet Page de Spring Data.
 *
 * @param page          numero de page, a partir de 0
 * @param taille        nombre maximal d'elements par page
 * @param totalElements nombre total d'elements
 * @param totalPages    nombre total de pages
 */
public record PageReponse<T>(List<T> elements, int page, int taille, long totalElements, int totalPages) {

    public static <E, T> PageReponse<T> depuis(Page<E> page, Function<E, T> conversion) {
        return new PageReponse<>(page.getContent().stream().map(conversion).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }
}
