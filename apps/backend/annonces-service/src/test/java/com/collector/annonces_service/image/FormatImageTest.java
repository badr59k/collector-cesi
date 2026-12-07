package com.collector.annonces_service.image;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FormatImageTest {

    @Test
    void detecteLesTroisFormatsParLeurSignature() {
        assertThat(FormatImage.detecter(ImagesDeTest.jpeg(2, 2))).contains(FormatImage.JPEG);
        assertThat(FormatImage.detecter(ImagesDeTest.png(2, 2))).contains(FormatImage.PNG);
        assertThat(FormatImage.detecter(ImagesDeTest.WEBP_SANS_PERTE)).contains(FormatImage.WEBP);
    }

    @Test
    void ignoreLesContenusInconnusOuTropCourts() {
        assertThat(FormatImage.detecter(new byte[0])).isEmpty();
        assertThat(FormatImage.detecter(new byte[] {(byte) 0xFF, (byte) 0xD8})).isEmpty();
        assertThat(FormatImage.detecter("GIF89a".getBytes())).isEmpty();
        assertThat(FormatImage.detecter("RIFF0000WAVE".getBytes())).isEmpty();
    }

    @Test
    void retrouveUnFormatDepuisSonTypeMime() {
        assertThat(FormatImage.depuisTypeMime("image/webp")).contains(FormatImage.WEBP);
        assertThat(FormatImage.depuisTypeMime("image/gif")).isEmpty();
        assertThat(FormatImage.JPEG.extension()).isEqualTo("jpg");
        assertThat(FormatImage.PNG.typeMime()).isEqualTo("image/png");
    }
}
