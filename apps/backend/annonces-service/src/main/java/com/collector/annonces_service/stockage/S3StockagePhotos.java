package com.collector.annonces_service.stockage;

import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.InputStream;

/**
 * Stockage S3 (MinIO) des photos. Les erreurs du SDK sont converties en exceptions metier,
 * sans propager leur message (qui peut contenir l'adresse du stockage).
 */
public class S3StockagePhotos implements StockagePhotos, AutoCloseable {

    private final S3Client client;
    private final String bucket;

    public S3StockagePhotos(S3Client client, String bucket) {
        this.client = client;
        this.bucket = bucket;
    }

    /** Libere les connexions du client S3 a l'arret de l'application. */
    @Override
    public void close() {
        client.close();
    }

    @Override
    public boolean disponible() {
        return true;
    }

    @Override
    public void deposer(String cle, byte[] contenu, String typeMime) {
        PutObjectRequest requete = PutObjectRequest.builder()
                .bucket(bucket)
                .key(cle)
                .contentType(typeMime)
                .contentLength((long) contenu.length)
                .build();
        try {
            client.putObject(requete, RequestBody.fromBytes(contenu));
        } catch (SdkException e) {
            throw new StockageIndisponibleException("Depot de la photo impossible", e);
        }
    }

    @Override
    public InputStream lire(String cle) {
        GetObjectRequest requete = GetObjectRequest.builder().bucket(bucket).key(cle).build();
        try {
            return client.getObject(requete);
        } catch (NoSuchKeyException e) {
            throw new ObjetIntrouvableException(cle);
        } catch (SdkException e) {
            throw new StockageIndisponibleException("Lecture de la photo impossible", e);
        }
    }

    @Override
    public void supprimer(String cle) {
        DeleteObjectRequest requete = DeleteObjectRequest.builder().bucket(bucket).key(cle).build();
        try {
            client.deleteObject(requete);
        } catch (SdkException e) {
            throw new StockageIndisponibleException("Suppression de la photo impossible", e);
        }
    }
}
