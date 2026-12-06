package com.collector.annonces_service.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Donnees qu'un vendeur peut saisir pour creer (POST) ou modifier (PUT) une annonce.
 *
 * <p>Ni le statut, ni le vendeur, ni l'identifiant ne font partie de ce contrat : ils sont
 * imposes par le serveur. Un champ en trop dans le JSON (par exemple "statut": "PUBLIEE")
 * est ignore et ne peut donc rien changer.
 *
 * <p>Limites alignees sur les colonnes PostgreSQL (VARCHAR(255), NUMERIC(38, 2)) :
 * prix de 0,01 a 99 999 999,99 avec au plus deux decimales.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AnnonceRequest(
        @NotBlank(message = "Le titre est obligatoire.")
        @Size(max = 120, message = "Le titre ne doit pas depasser 120 caracteres.")
        String titre,

        @NotBlank(message = "La description est obligatoire.")
        @Size(max = 255, message = "La description ne doit pas depasser 255 caracteres.")
        String description,

        @NotNull(message = "Le prix est obligatoire.")
        @Positive(message = "Le prix doit etre strictement positif.")
        @Digits(integer = 8, fraction = 2,
                message = "Le prix doit avoir au plus 8 chiffres avant la virgule et 2 apres.")
        BigDecimal prix) {
}
