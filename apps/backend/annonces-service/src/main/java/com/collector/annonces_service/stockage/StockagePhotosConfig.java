package com.collector.annonces_service.stockage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.net.URI;
import java.time.Duration;

/**
 * Client S3 des photos. MinIO impose l'adressage par chemin (path-style) ; les sommes de
 * controle ne sont calculees que lorsque l'API S3 les exige, pour rester compatible avec les
 * services S3 autres qu'AWS.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ProprietesStockagePhotos.class)
public class StockagePhotosConfig {

    private static final Logger LOG = LoggerFactory.getLogger(StockagePhotosConfig.class);

    // Le client S3 est ferme a l'arret (S3StockagePhotos#close, methode detectee par Spring).
    @Bean
    StockagePhotos stockagePhotos(ProprietesStockagePhotos proprietes) {
        if (!proprietes.complete()) {
            LOG.warn("Stockage des photos desactive : configuration S3 incomplete ({})", proprietes);
            return new StockagePhotosIndisponible();
        }
        S3Client client = S3Client.builder()
                .endpointOverride(URI.create(proprietes.endpoint()))
                .region(Region.of(proprietes.region()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(proprietes.accessKey(), proprietes.secretKey())))
                .forcePathStyle(true)
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .httpClient(UrlConnectionHttpClient.builder()
                        .connectionTimeout(Duration.ofSeconds(5))
                        .socketTimeout(Duration.ofSeconds(30))
                        .build())
                .overrideConfiguration(configuration -> configuration.apiCallTimeout(Duration.ofSeconds(60)))
                .build();
        LOG.info("Stockage des photos active ({})", proprietes);
        return new S3StockagePhotos(client, proprietes.bucket());
    }
}
