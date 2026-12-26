package com.wdenberg.task.domain.repository;

import com.wdenberg.task.domain.model.RefreshToken;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    @Query(value = """
            SELECT s.* FROM tb_refresh_tokens s
            JOIN tb_refresh_credentials c ON c.session_id = s.id
            WHERE c.digest = :digest FOR UPDATE OF s
            """, nativeQuery = true)
    Optional<RefreshToken> lockByDigest(String digest);

    @Modifying
    @Query(value = "INSERT INTO tb_refresh_credentials(digest, session_id) VALUES (:digest, :sessionId)",
            nativeQuery = true)
    void remember(String digest, UUID sessionId);

    @Query(value = "SELECT EXISTS(SELECT 1 FROM tb_refresh_credentials WHERE digest = :digest AND session_id = :id)",
            nativeQuery = true)
    boolean belongsTo(String digest, UUID id);

    @EntityGraph(attributePaths = "user")
    Optional<RefreshToken> findByIdAndUserId(UUID id, UUID userId);

    @Modifying
    @Query("delete from RefreshToken s where s.user.id = :userId")
    void deleteByUserId(UUID userId);

    List<RefreshToken> findByUserIdOrderByCreatedAtDesc(UUID userId);
}
