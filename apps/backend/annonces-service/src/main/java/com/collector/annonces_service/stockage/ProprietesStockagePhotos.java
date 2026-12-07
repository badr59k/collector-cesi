package com.collector.annonces_service.stockage;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/**
 * Configuration S3 des photos (prefixe collector.photos.s3), alimentee par variables
 * d'environnement. Aucune valeur secrete par defaut.
 *
 * @param endpoint  adresse du service S3, par exemple http://minio.collector.svc.cluster.local:9000
 * @param region    region de signature (MinIO accepte us-east-1)
 * @param bucket    bucket prive des photos
 * @param accessKey identifiant du compte technique dedie (jamais le compte administrateur)
 * @param secretKey secret du compte technique dedie
 */
@ConfigurationProperties(prefix = "collector.photos.s3")
public record ProprietesStockagePhotos(
        String endpoint, String region, String bucket, String accessKey, String secretKey) {

    /** Vrai si toutes les valeurs necessaires a la connexion sont renseignees. */
    public boolean complete() {
        return StringUtils.hasText(endpoint) && StringUtils.hasText(region) && StringUtils.hasText(bucket)
                && StringUtils.hasText(accessKey) && StringUtils.hasText(secretKey);
    }

    /** Ne revele jamais les identifiants (journaux, messages d'erreur). */
    @Override
    public String toString() {
        return "ProprietesStockagePhotos[endpoint=" + endpoint + ", region=" + region + ", bucket=" + bucket
                + ", identifiants=" + (StringUtils.hasText(accessKey) ? "renseignes" : "absents") + "]";
    }
}
