package com.wdenberg.task.domain.repository;

import com.wdenberg.task.domain.model.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByToken(String token);

    Optional<RefreshToken> findByJti(String jti);

    void deleteByUserId(UUID userId);

    List<RefreshToken> findByUserIdOrderByCreatedAtDesc(UUID userId);
}
