package com.collector.annonces_service.repository;

import com.collector.annonces_service.model.PhotoAnnonce;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** Metadonnees des photos d'annonces. */
public interface PhotoAnnonceRepository extends JpaRepository<PhotoAnnonce, Long> {

    /** Photos d'une annonce dans l'ordre d'affichage. */
    List<PhotoAnnonce> findByAnnonceIdOrderByOrdreAsc(Long annonceId);

    /** Photo appartenant a cette annonce : une photo d'une autre annonce n'est jamais trouvee. */
    Optional<PhotoAnnonce> findByIdAndAnnonceId(Long id, Long annonceId);

    /** Positions deja occupees sur une annonce. */
    @Query("SELECT p.ordre FROM PhotoAnnonce p WHERE p.annonceId = :annonceId")
    List<Short> ordresOccupes(@Param("annonceId") Long annonceId);

    long countByAnnonceId(Long annonceId);
}
