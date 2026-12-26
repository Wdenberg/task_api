package com.wdenberg.task.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProfilePhotoServiceTest {

    private static byte[] encode(BufferedImage image, String format) throws IOException {
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, format, output);
        return output.toByteArray();
    }

    private static BufferedImage decode(ProfilePhotoService.Photo photo) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(photo.content()));
    }

    /** Insere um EXIF com a orientação e um texto que não pode sobreviver ao processamento. */
    private static byte[] withExif(byte[] jpeg, int orientation) {
        byte[] secret = "GPS-SECRETO".getBytes(StandardCharsets.US_ASCII);
        int length = 2 + 6 + 26 + secret.length;
        var out = ByteBuffer.allocate(jpeg.length + 2 + length);
        out.put(jpeg, 0, 2).putShort((short) 0xFFE1).putShort((short) length)
                .put("Exif\0\0".getBytes(StandardCharsets.US_ASCII))
                .putShort((short) 0x4D4D).putShort((short) 42).putInt(8)
                .putShort((short) 1).putShort((short) 0x0112).putShort((short) 3).putInt(1)
                .putShort((short) orientation).putShort((short) 0).putInt(0);
        // O IFD termina 26 bytes após o início do TIFF.
        return out.put(secret).put(jpeg, 2, jpeg.length - 2).array();
    }

    @Test
    void acceptsPhonePhotoAndShrinksIt() throws Exception {
        var photo = ProfilePhotoService.process(encode(new BufferedImage(4000, 3000, BufferedImage.TYPE_INT_RGB), "jpg"));
        var image = decode(photo);
        assertThat(photo.mediaType()).isEqualTo("image/jpeg");
        assertThat(image.getWidth()).isEqualTo(1024);
        assertThat(image.getHeight()).isEqualTo(768);
    }

    // Canto da imagem final onde deve aparecer o vermelho que estava em cima, à esquerda.
    @ParameterizedTest
    @CsvSource({"1,false,false", "2,true,false", "3,true,true", "4,false,true",
            "5,false,false", "6,true,false", "7,true,true", "8,false,true"})
    void appliesCameraRotationAndDropsMetadata(int orientation, boolean right, boolean bottom) throws Exception {
        var source = new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB);
        var graphics = source.createGraphics();
        graphics.setColor(Color.RED);
        graphics.fillRect(0, 0, 40, 40);
        graphics.dispose();

        var photo = ProfilePhotoService.process(withExif(encode(source, "jpg"), orientation));

        var image = decode(photo);
        assertThat(image.getWidth()).isEqualTo(orientation >= 5 ? 100 : 200);
        assertThat(image.getHeight()).isEqualTo(orientation >= 5 ? 200 : 100);
        int x = right ? image.getWidth() - 15 : 15;
        int y = bottom ? image.getHeight() - 15 : 15;
        assertThat(new Color(image.getRGB(x, y)).getRed()).isGreaterThan(200);
        assertThat(new String(photo.content(), StandardCharsets.ISO_8859_1)).doesNotContain("GPS-SECRETO");
    }

    @Test
    void keepsPngTransparencyWithoutEnlarging() throws Exception {
        var image = decode(ProfilePhotoService.process(
                encode(new BufferedImage(50, 30, BufferedImage.TYPE_INT_ARGB), "png")));
        assertThat(image.getWidth()).isEqualTo(50);
        assertThat(image.getRGB(10, 10) >>> 24).isZero();
    }

    @Test
    void worstCasePngFitsDatabaseLimit() throws Exception {
        var noise = new BufferedImage(1024, 1024, BufferedImage.TYPE_INT_ARGB);
        var random = new java.util.Random(1);
        for (int y = 0; y < 1024; y++) {
            for (int x = 0; x < 1024; x++) noise.setRGB(x, y, random.nextInt());
        }
        assertThat(ProfilePhotoService.process(encode(noise, "png")).content().length).isLessThanOrEqualTo(5_242_880);
    }

    @Test
    void rejectsOversizedAndUnsupportedImagesWithReason() throws Exception {
        byte[] wide = encode(new BufferedImage(12_001, 1, BufferedImage.TYPE_INT_RGB), "png");
        byte[] gif = encode(new BufferedImage(5, 5, BufferedImage.TYPE_INT_RGB), "gif");
        assertThatThrownBy(() -> ProfilePhotoService.process(wide)).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("50 megapixels");
        assertThatThrownBy(() -> ProfilePhotoService.process(gif)).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("JPEG ou PNG");
    }
}
