package com.collector.annonces_service.image;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValidateurImageTest {

    private final ValidateurImage validateur = new ValidateurImage();

    // --- Formats acceptes : decodage reel ---

    @Test
    void jpegValide() {
        ImageValidee image = validateur.valider(ImagesDeTest.jpeg(320, 200), "image/jpeg");

        assertThat(image.format()).isEqualTo(FormatImage.JPEG);
        assertThat(image.largeur()).isEqualTo(320);
        assertThat(image.hauteur()).isEqualTo(200);
        assertThat(image.taille()).isPositive();
    }

    @Test
    void pngValide() {
        ImageValidee image = validateur.valider(ImagesDeTest.png(64, 48), "image/png");

        assertThat(image.format()).isEqualTo(FormatImage.PNG);
        assertThat(image.largeur()).isEqualTo(64);
        assertThat(image.hauteur()).isEqualTo(48);
    }

    @Test
    void webpSansPerteAvecPerteEtAlphaValides() {
        for (byte[] webp : new byte[][] {
            ImagesDeTest.WEBP_SANS_PERTE, ImagesDeTest.WEBP_AVEC_PERTE, ImagesDeTest.WEBP_ALPHA}) {
            ImageValidee image = validateur.valider(webp, "image/webp");
            assertThat(image.format()).isEqualTo(FormatImage.WEBP);
            assertThat(image.largeur()).isEqualTo(1);
            assertThat(image.hauteur()).isEqualTo(1);
        }
    }

    @Test
    void typeDeclareInsensibleALaCasse() {
        assertThat(validateur.valider(ImagesDeTest.png(4, 4), " IMAGE/PNG ").format()).isEqualTo(FormatImage.PNG);
    }

    @Test
    void contenuCopieDefensivement() {
        byte[] octets = ImagesDeTest.png(4, 4);
        ImageValidee image = validateur.valider(octets, "image/png");

        octets[0] = 0;
        assertThat(image.contenu()[0]).isEqualTo((byte) 0x89);
        image.contenu()[0] = 0;
        assertThat(image.contenu()[0]).isEqualTo((byte) 0x89);
    }

    // --- Type declare faux ou format refuse : 415 ---

    @Test
    void fauxContentTypeRefuse() {
        assertThatThrownBy(() -> validateur.valider(ImagesDeTest.png(4, 4), "image/jpeg"))
                .isInstanceOf(FormatPhotoNonAccepteException.class);
        assertThatThrownBy(() -> validateur.valider(ImagesDeTest.jpeg(4, 4), "image/webp"))
                .isInstanceOf(FormatPhotoNonAccepteException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"application/octet-stream", "image/gif"})
    void typeDeclareAbsentOuNonAccepteRefuse(String type) {
        assertThatThrownBy(() -> validateur.valider(ImagesDeTest.png(4, 4), type))
                .isInstanceOf(FormatPhotoNonAccepteException.class);
    }

    @Test
    void formatInconnuRefuseMemeAvecUnTypeAccepte() {
        assertThatThrownBy(() -> validateur.valider("<svg></svg>".getBytes(), "image/png"))
                .isInstanceOf(FormatPhotoNonAccepteException.class);
        assertThatThrownBy(() -> validateur.valider("GIF89a\u0001\u0000".getBytes(), "image/png"))
                .isInstanceOf(FormatPhotoNonAccepteException.class);
    }

    // --- Fichiers corrompus ou demesures : 422 ---

    @Test
    void fichierVideRefuse() {
        assertThatThrownBy(() -> validateur.valider(new byte[0], "image/png"))
                .isInstanceOf(PhotoInvalideException.class);
        assertThatThrownBy(() -> validateur.valider(null, "image/png"))
                .isInstanceOf(PhotoInvalideException.class);
    }

    @Test
    void jpegTronqueOuCorrompuRefuse() {
        byte[] jpeg = ImagesDeTest.jpeg(320, 200);
        byte[] corrompu = jpeg.clone();
        Arrays.fill(corrompu, 200, corrompu.length, (byte) 0xFF);

        assertThatThrownBy(() -> validateur.valider(Arrays.copyOf(jpeg, 40), "image/jpeg"))
                .isInstanceOf(PhotoInvalideException.class);
        assertThatThrownBy(() -> validateur.valider(corrompu, "image/jpeg"))
                .isInstanceOf(PhotoInvalideException.class);
    }

    @Test
    void pngTronqueRefuse() {
        assertThatThrownBy(() -> validateur.valider(Arrays.copyOf(ImagesDeTest.png(64, 48), 60), "image/png"))
                .isInstanceOf(PhotoInvalideException.class);
    }

    @Test
    void webpCorrompuOuIncompletRefuse() {
        byte[] corrompu = ImagesDeTest.WEBP_AVEC_PERTE.clone();
        Arrays.fill(corrompu, 20, corrompu.length, (byte) 0);

        assertThatThrownBy(() -> validateur.valider(corrompu, "image/webp"))
                .isInstanceOf(PhotoInvalideException.class);
        assertThatThrownBy(() -> validateur.valider(Arrays.copyOf(ImagesDeTest.WEBP_SANS_PERTE, 12), "image/webp"))
                .isInstanceOf(PhotoInvalideException.class);
    }

    @Test
    void dimensionsDemesureesRefuseesAvantDecodage() {
        assertThatThrownBy(() -> validateur.valider(ImagesDeTest.pngBinaire(ValidateurImage.COTE_MAX + 1, 1), "image/png"))
                .isInstanceOf(PhotoInvalideException.class)
                .hasMessageContaining("Dimensions");
        // 7000 x 6000 = 42 millions de pixels : au-dela de 40 millions, meme sous 8000 par cote.
        assertThatThrownBy(() -> validateur.valider(ImagesDeTest.pngBinaire(7000, 6000), "image/png"))
                .isInstanceOf(PhotoInvalideException.class)
                .hasMessageContaining("40 millions");
    }

    @Test
    void grandeImageDansLesLimitesAcceptee() {
        ImageValidee image = validateur.valider(ImagesDeTest.pngBinaire(8000, 5000), "image/png");

        assertThat(image.largeur()).isEqualTo(8000);
        assertThat(image.hauteur()).isEqualTo(5000);
    }

    // --- Taille : 413 ---

    @Test
    void plusDe5MoRefuse() {
        byte[] gros = new byte[ValidateurImage.TAILLE_MAX + 1];
        gros[0] = (byte) 0xFF;
        gros[1] = (byte) 0xD8;
        gros[2] = (byte) 0xFF;

        assertThatThrownBy(() -> validateur.valider(gros, "image/jpeg"))
                .isInstanceOf(PhotoTropVolumineuseException.class);
    }
}
