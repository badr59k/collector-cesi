package com.collector.annonces_service.stockage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class S3StockagePhotosTest {

    private static final String BUCKET = "collector-annonces-photos";
    private static final String CLE = "annonces/7/4f6c.jpg";

    @Mock
    private S3Client client;

    private S3StockagePhotos stockage() {
        return new S3StockagePhotos(client, BUCKET);
    }

    @Test
    void deposeDansLeBucketAvecTypeEtTaille() {
        stockage().deposer(CLE, new byte[] {1, 2, 3}, "image/jpeg");

        ArgumentCaptor<PutObjectRequest> requete = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(client).putObject(requete.capture(), any(RequestBody.class));
        assertThat(requete.getValue().bucket()).isEqualTo(BUCKET);
        assertThat(requete.getValue().key()).isEqualTo(CLE);
        assertThat(requete.getValue().contentType()).isEqualTo("image/jpeg");
        assertThat(requete.getValue().contentLength()).isEqualTo(3L);
    }

    @Test
    void erreurDuSdkAuDepotConvertieSansDetail() {
        when(client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(SdkClientException.create("Connexion refusee vers http://minio:9000"));

        assertThatThrownBy(() -> stockage().deposer(CLE, new byte[] {1}, "image/png"))
                .isInstanceOf(StockageIndisponibleException.class)
                .hasMessage("Depot de la photo impossible");
    }

    @Test
    void litLObjetDuBucket() {
        ResponseInputStream<GetObjectResponse> flux = new ResponseInputStream<>(
                GetObjectResponse.builder().contentType("image/jpeg").build(),
                AbortableInputStream.create(new ByteArrayInputStream(new byte[] {1, 2, 3})));
        when(client.getObject(any(GetObjectRequest.class))).thenReturn(flux);

        InputStream lu = stockage().lire(CLE);

        assertThat(lu).isSameAs(flux);
        ArgumentCaptor<GetObjectRequest> requete = ArgumentCaptor.forClass(GetObjectRequest.class);
        verify(client).getObject(requete.capture());
        assertThat(requete.getValue().bucket()).isEqualTo(BUCKET);
        assertThat(requete.getValue().key()).isEqualTo(CLE);
    }

    @Test
    void objetAbsentSignale() {
        when(client.getObject(any(GetObjectRequest.class))).thenThrow(NoSuchKeyException.builder().build());

        assertThatThrownBy(() -> stockage().lire(CLE)).isInstanceOf(ObjetIntrouvableException.class);
    }

    @Test
    void erreurDeLectureConvertie() {
        when(client.getObject(any(GetObjectRequest.class))).thenThrow(SdkClientException.create("delai depasse"));

        assertThatThrownBy(() -> stockage().lire(CLE)).isInstanceOf(StockageIndisponibleException.class);
    }

    @Test
    void supprimeLObjet() {
        stockage().supprimer(CLE);

        ArgumentCaptor<DeleteObjectRequest> requete = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(client).deleteObject(requete.capture());
        assertThat(requete.getValue().bucket()).isEqualTo(BUCKET);
        assertThat(requete.getValue().key()).isEqualTo(CLE);
    }

    @Test
    void erreurDeSuppressionConvertie() {
        when(client.deleteObject(any(DeleteObjectRequest.class))).thenThrow(SdkClientException.create("refus"));

        assertThatThrownBy(() -> stockage().supprimer(CLE)).isInstanceOf(StockageIndisponibleException.class);
    }

    @Test
    void disponibleEtFermeLeClient() {
        S3StockagePhotos stockage = stockage();

        assertThat(stockage.disponible()).isTrue();
        stockage.close();
        verify(client).close();
    }
}
