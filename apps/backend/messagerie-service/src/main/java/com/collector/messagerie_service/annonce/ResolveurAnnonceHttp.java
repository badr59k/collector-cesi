package com.collector.messagerie_service.annonce;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import java.util.Optional;
import java.util.Set;

/**
 * Adaptateur HTTP vers le contrat interne d'annonces-service :
 * {@code GET /api/interne/annonces/{id}/contact}, avec un jeton de service (client credentials).
 *
 * <p>Le jeton est ajoute par le RestClient fourni (OAuth2ClientHttpRequestInterceptor, voir
 * ResolutionAnnonceConfig). Le jeton de l'utilisateur n'est jamais transmis.
 *
 * <p>Seule une reponse 200 complete et coherente, ou un 404, est acceptee. Toute autre situation
 * (panne, delai, 401/403, 5xx, corps invalide, statut inconnu) leve
 * {@link AnnoncesIndisponiblesException} : la messagerie echoue en mode ferme.
 */
public class ResolveurAnnonceHttp implements ResolveurAnnonce {

    static final String CHEMIN = "/api/interne/annonces/{id}/contact";

    private static final Set<String> STATUTS = Set.of(AnnonceContact.PUBLIEE, AnnonceContact.EN_ATTENTE, AnnonceContact.REFUSEE);

    /** Corps attendu ; les champs inconnus sont ignores. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ReponseContact(Long annonceId, String statut, String vendeurId) {
    }

    private final RestClient restClient;

    public ResolveurAnnonceHttp(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public Optional<AnnonceContact> resoudre(long annonceId) {
        try {
            return restClient.get()
                    .uri(CHEMIN, annonceId)
                    .accept(MediaType.APPLICATION_JSON)
                    .exchange((requete, reponse) -> {
                        if (reponse.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
                            return Optional.<AnnonceContact>empty();
                        }
                        if (!reponse.getStatusCode().isSameCodeAs(HttpStatus.OK)) {
                            throw new AnnoncesIndisponiblesException(
                                    "Reponse " + reponse.getStatusCode().value() + " d'annonces-service");
                        }
                        return Optional.of(valider(reponse.bodyTo(ReponseContact.class), annonceId));
                    });
        } catch (AnnoncesIndisponiblesException e) {
            throw e;
        } catch (RuntimeException e) {
            // Panne reseau, delai depasse, jeton de service impossible a obtenir, JSON illisible.
            throw new AnnoncesIndisponiblesException("annonces-service injoignable : " + e.getClass().getSimpleName(), e);
        }
    }

    private static AnnonceContact valider(ReponseContact corps, long annonceId) {
        if (corps == null || corps.annonceId() == null || corps.annonceId() != annonceId
                || corps.statut() == null || !STATUTS.contains(corps.statut())) {
            throw new AnnoncesIndisponiblesException("Reponse incoherente d'annonces-service");
        }
        return new AnnonceContact(annonceId, corps.statut(), corps.vendeurId());
    }
}
