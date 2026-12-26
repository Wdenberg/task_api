package com.wdenberg.task.infra.security;

import com.auth0.jwt.JWT;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TokenServiceTest {
    private final TokenService tokens = new TokenService("integration-only-secret-0123456789");
    private final UUID user = UUID.randomUUID();
    private final UUID session = UUID.randomUUID();

    @Test
    void accessExpiresInFifteenMinutesEvenIfFamilyIsActive() {
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        var jwt = tokens.issue(user, session, now, now.plusSeconds(604800));
        assertThat(JWT.decode(jwt).getExpiresAtAsInstant()).isEqualTo(now.plusSeconds(900));
        assertThat(tokens.verify(jwt)).contains(new TokenService.Session(user, session));
        var expired = tokens.issue(user, session, now.minusSeconds(901), now.plusSeconds(604800));
        assertThat(tokens.verify(expired)).isEmpty();
    }

    @Test
    void refusesShortSigningKey() {
        assertThatThrownBy(() -> new TokenService("short")).isInstanceOf(IllegalArgumentException.class);
    }
}
