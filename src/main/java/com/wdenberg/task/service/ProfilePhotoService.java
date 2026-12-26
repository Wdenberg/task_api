package com.wdenberg.task.service;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Semaphore;

@Service
@RequiredArgsConstructor
public class ProfilePhotoService {
    private static final int MAX_SIDE = 1024;
    private static final int MAX_SOURCE_SIDE = 12_000;
    private static final long MAX_SOURCE_PIXELS = 51_000_000;
    // Decodificar imagens grandes consome memória. Limite quantas são processadas ao mesmo tempo.
    private static final Semaphore SLOTS = new Semaphore(2);
    private final JdbcTemplate jdbc;

    public record Photo(String mediaType, byte[] content) {}

    public boolean exists(UUID userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM tb_profile_photos WHERE user_id = ?)", Boolean.class, userId));
    }

    public Optional<Photo> find(UUID userId) {
        return jdbc.query("SELECT media_type, content FROM tb_profile_photos WHERE user_id = ?",
                (rs, row) -> new Photo(rs.getString(1), rs.getBytes(2)), userId).stream().findFirst();
    }

    public boolean create(UUID userId, MultipartFile file) {
        Photo photo = read(file);
        return jdbc.update("""
                INSERT INTO tb_profile_photos (user_id, media_type, content)
                VALUES (?, ?, ?) ON CONFLICT (user_id) DO NOTHING
                """, userId, photo.mediaType(), photo.content()) == 1;
    }

    public boolean replace(UUID userId, MultipartFile file) {
        Photo photo = read(file);
        return jdbc.update("UPDATE tb_profile_photos SET media_type = ?, content = ? WHERE user_id = ?",
                photo.mediaType(), photo.content(), userId) == 1;
    }

    public boolean delete(UUID userId) {
        return jdbc.update("DELETE FROM tb_profile_photos WHERE user_id = ?", userId) == 1;
    }

    private Photo read(MultipartFile file) {
        if (file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "O arquivo está vazio.");
        }
        SLOTS.acquireUninterruptibly();
        try {
            return process(file.getBytes());
        } catch (IOException | IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A imagem está corrompida ou é inválida.", ex);
        } finally {
            SLOTS.release();
        }
    }

    /** Reduz, aplica a rotação da câmera e regrava a imagem sem os metadados originais. */
    static Photo process(byte[] source) throws IOException {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(source))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw unsupported();
            var reader = readers.next();
            try {
                boolean jpeg = switch (reader.getFormatName()) {
                    case "JPEG" -> true;
                    case "png", "PNG" -> false;
                    default -> throw unsupported();
                };
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width > MAX_SOURCE_SIDE || height > MAX_SOURCE_SIDE || (long) width * height > MAX_SOURCE_PIXELS) {
                    throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                            "A imagem deve ter no máximo 50 megapixels e 12000 pixels por lado.");
                }
                // Descarta pixels já na leitura, mantendo ao menos o dobro do tamanho final.
                int step = Math.max(1, Math.max(width, height) / (MAX_SIDE * 2));
                var params = reader.getDefaultReadParam();
                params.setSourceSubsampling(step, step, 0, 0);
                var image = resize(reader.read(0, params), jpeg);
                if (jpeg) image = orient(image, orientation(source));
                return new Photo(jpeg ? MediaType.IMAGE_JPEG_VALUE : MediaType.IMAGE_PNG_VALUE, encode(image, jpeg));
            } finally {
                reader.dispose();
            }
        }
    }

    private static ResponseStatusException unsupported() {
        return new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Envie uma imagem JPEG ou PNG.");
    }

    private static BufferedImage resize(BufferedImage image, boolean jpeg) {
        double scale = Math.min(1, (double) MAX_SIDE / Math.max(image.getWidth(), image.getHeight()));
        int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
        var result = new BufferedImage(width, height,
                jpeg ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        var graphics = result.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(image, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return result;
    }

    private static BufferedImage orient(BufferedImage image, int orientation) {
        int w = image.getWidth();
        int h = image.getHeight();
        var transform = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> null;
        };
        if (transform == null) return image;
        boolean swap = orientation >= 5;
        var result = new BufferedImage(swap ? h : w, swap ? w : h, image.getType());
        var graphics = result.createGraphics();
        try {
            graphics.drawImage(image, transform, null);
        } finally {
            graphics.dispose();
        }
        return result;
    }

    /** Lê a orientação EXIF (1 a 8) do JPEG. Sem EXIF legível, considera a imagem na posição normal. */
    private static int orientation(byte[] jpeg) {
        try {
            var data = ByteBuffer.wrap(jpeg);
            int offset = 2;
            while ((data.get(offset) & 0xFF) == 0xFF) {
                int marker = data.get(offset + 1) & 0xFF;
                if (marker == 0xDA || marker == 0xD9) return 1;
                int length = data.getShort(offset + 2) & 0xFFFF;
                if (length < 2) return 1;
                if (marker == 0xE1 && length >= 16 && data.getInt(offset + 4) == 0x45786966) { // "Exif"
                    return tiffOrientation(data.slice(offset + 10, length - 8));
                }
                offset += 2 + length;
            }
        } catch (IndexOutOfBoundsException malformed) {
            // Metadados corrompidos não impedem o uso da imagem.
        }
        return 1;
    }

    private static int tiffOrientation(ByteBuffer tiff) {
        tiff.order(tiff.getShort(0) == 0x4949 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        int directory = tiff.getInt(4);
        int entries = tiff.getShort(directory) & 0xFFFF;
        for (int i = 0; i < entries; i++) {
            int entry = directory + 2 + i * 12;
            if (tiff.getShort(entry) == 0x0112) return tiff.getShort(entry + 8);
        }
        return 1;
    }

    private static byte[] encode(BufferedImage image, boolean jpeg) throws IOException {
        var output = new ByteArrayOutputStream();
        var writer = ImageIO.getImageWritersByFormatName(jpeg ? "jpeg" : "png").next();
        try (var stream = new MemoryCacheImageOutputStream(output)) {
            writer.setOutput(stream);
            var params = writer.getDefaultWriteParam();
            if (jpeg) {
                params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                params.setCompressionQuality(0.85f);
            }
            writer.write(null, new IIOImage(image, null, null), params);
        } finally {
            writer.dispose();
        }
        return output.toByteArray();
    }
}
