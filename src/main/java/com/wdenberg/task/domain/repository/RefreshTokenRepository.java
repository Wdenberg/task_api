package com.wdenberg.task.domain.repository;

import com.wdenberg.task.domain.model.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RefreshToken> findByToken(String token);

    @EntityGraph(attributePaths = "user")
    Optional<RefreshToken> findByJtiAndUserId(String jti, UUID userId);

    void deleteByUserId(UUID userId);

    List<RefreshToken> findByUserIdOrderByCreatedAtDesc(UUID userId);
}
