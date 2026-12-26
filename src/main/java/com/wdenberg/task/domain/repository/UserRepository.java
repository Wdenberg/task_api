package com.wdenberg.task.domain.repository;

import com.wdenberg.task.domain.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Repository;

import java.util.UUID;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

@Repository
public interface UserRepository  extends JpaRepository<User, UUID> {
    @Query(value = """
            SELECT id FROM tb_users WHERE id = :id AND email = :email AND password = :passwordHash FOR SHARE
            """, nativeQuery = true)
    Optional<UUID> lockAuthenticatedUser(UUID id, String email, String passwordHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<User> findLockedById(UUID id);

    UserDetails findByEmail(String email);
}
