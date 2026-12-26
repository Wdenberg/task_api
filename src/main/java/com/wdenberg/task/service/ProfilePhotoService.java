package com.wdenberg.task.service;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ProfilePhotoService {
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
        Photo photo = validate(file);
        return jdbc.update("""
                INSERT INTO tb_profile_photos (user_id, media_type, content)
                VALUES (?, ?, ?) ON CONFLICT (user_id) DO NOTHING
                """, userId, photo.mediaType(), photo.content()) == 1;
    }

    public boolean replace(UUID userId, MultipartFile file) {
        Photo photo = validate(file);
        return jdbc.update("UPDATE tb_profile_photos SET media_type = ?, content = ? WHERE user_id = ?",
                photo.mediaType(), photo.content(), userId) == 1;
    }

    public boolean delete(UUID userId) {
        return jdbc.update("DELETE FROM tb_profile_photos WHERE user_id = ?", userId) == 1;
    }

    private Photo validate(MultipartFile file) {
        if (file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Arquivo vazio");
        }
        try (var stream = file.getInputStream();
             var input = new MemoryCacheImageInputStream(stream)) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
            }
            var reader = readers.next();
            try {
                String type = switch (reader.getFormatName()) {
                    case "JPEG" -> MediaType.IMAGE_JPEG_VALUE;
                    case "png", "PNG" -> MediaType.IMAGE_PNG_VALUE;
                    default -> throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
                };
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width > 4096 || height > 4096 || (long) width * height > 8_000_000) {
                    throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
                }
                reader.read(0);
                return new Photo(type, file.getBytes());
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Imagem inválida", ex);
        }
    }
}
