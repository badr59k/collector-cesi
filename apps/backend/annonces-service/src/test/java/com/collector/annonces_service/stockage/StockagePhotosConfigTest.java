package com.collector.annonces_service.stockage;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StockagePhotosConfigTest {

    private final StockagePhotosConfig config = new StockagePhotosConfig();

    @Test
    void sansIdentifiantsLeStockageEstDesactive() {
        ProprietesStockagePhotos incompletes = new ProprietesStockagePhotos(
                "http://minio.collector.svc.cluster.local:9000", "us-east-1", "collector-annonces-photos", "", null);

        StockagePhotos stockage = config.stockagePhotos(incompletes);

        assertThat(stockage).isInstanceOf(StockagePhotosIndisponible.class);
        assertThat(stockage.disponible()).isFalse();
    }

    @Test
    void configurationCompleteCreeLeClientS3SansConnexion() throws Exception {
        ProprietesStockagePhotos proprietes = new ProprietesStockagePhotos(
                "http://minio.collector.svc.cluster.local:9000", "us-east-1", "collector-annonces-photos",
                "identifiant-de-test", "secret-de-test");

        StockagePhotos stockage = config.stockagePhotos(proprietes);

        assertThat(stockage).isInstanceOf(S3StockagePhotos.class);
        assertThat(stockage.disponible()).isTrue();
        ((S3StockagePhotos) stockage).close();
    }

    @Test
    void lesIdentifiantsNApparaissentJamaisDansLesJournaux() {
        ProprietesStockagePhotos proprietes = new ProprietesStockagePhotos(
                "http://minio:9000", "us-east-1", "collector-annonces-photos", "cle-acces-secrete", "secret-tres-prive");

        assertThat(proprietes.toString())
                .doesNotContain("cle-acces-secrete")
                .doesNotContain("secret-tres-prive")
                .contains("identifiants=renseignes");
        assertThat(new ProprietesStockagePhotos(null, "us-east-1", "b", null, null).toString())
                .contains("identifiants=absents");
    }

    @Test
    void stockageIndisponibleRefuseToutesLesOperations() {
        StockagePhotosIndisponible stockage = new StockagePhotosIndisponible();

        assertThatThrownBy(() -> stockage.deposer("cle", new byte[] {1}, "image/png"))
                .isInstanceOf(StockageIndisponibleException.class);
        assertThatThrownBy(() -> stockage.lire("cle")).isInstanceOf(StockageIndisponibleException.class);
        assertThatThrownBy(() -> stockage.supprimer("cle")).isInstanceOf(StockageIndisponibleException.class);
    }
}
