package com.wdenberg.task.infra.security;

import com.wdenberg.task.exception.TooManyLoginAttemptsException;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginAttemptLimiterTest {
    private Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final LoginAttemptLimiter limiter = new LoginAttemptLimiter(3, 5, Duration.ofMinutes(15), clock);

    private void fail(String email, String ip) {
        assertThatThrownBy(() -> limiter.attempt(email, ip, () -> { throw new BadCredentialsException("x"); }))
                .isInstanceOf(BadCredentialsException.class);
    }

    private void assertBlocked(String email, String ip) {
        assertThatThrownBy(() -> limiter.attempt(email, ip, () -> "ok"))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void blocksUntilWindowEndsWithoutExtendingIt() {
        for (int i = 0; i < 3; i++) fail("a@x.dev", "1");
        now = now.plus(Duration.ofMinutes(14));
        assertBlocked("a@x.dev", "1");
        assertBlocked(" A@X.dev ", "1");
        assertThat(limiter.attempt("a@x.dev", "2", () -> "ok")).isEqualTo("ok");
        now = now.plus(Duration.ofMinutes(1));
        assertThat(limiter.attempt("a@x.dev", "1", () -> "ok")).isEqualTo("ok");
    }

    @Test
    void successResetsCount() {
        for (int round = 0; round < 3; round++) {
            fail("a@x.dev", "1");
            fail("a@x.dev", "1");
            assertThat(limiter.attempt("a@x.dev", "1", () -> "ok")).isEqualTo("ok");
        }
    }

    @Test
    void limitsAccountAcrossAddresses() {
        for (int i = 0; i < 5; i++) fail("a@x.dev", "ip" + i);
        assertBlocked("a@x.dev", "novo");
        assertThat(limiter.attempt("b@x.dev", "novo", () -> "ok")).isEqualTo("ok");
    }

    @Test
    void internalFailuresDoNotCount() {
        for (int i = 0; i < 10; i++) {
            assertThatThrownBy(() -> limiter.attempt("a@x.dev", "1", () -> { throw new IllegalStateException(); }))
                    .isInstanceOf(IllegalStateException.class);
        }
        assertThat(limiter.attempt(null, "1", () -> "ok")).isEqualTo("ok");
        assertThat(limiter.attempt("a@x.dev", "1", () -> "ok")).isEqualTo("ok");
    }

    @Test
    void concurrentRequestsCannotExceedLimit() throws Exception {
        var checked = new AtomicInteger();
        var blocked = new AtomicInteger();
        var allBlocked = new CountDownLatch(17);
        try (var pool = Executors.newFixedThreadPool(20)) {
            for (int i = 0; i < 20; i++) {
                pool.submit(() -> {
                    try {
                        limiter.attempt("a@x.dev", "1", () -> {
                            checked.incrementAndGet();
                            try {
                                // Mantém as tentativas aceitas em andamento enquanto as demais chegam.
                                allBlocked.await(5, java.util.concurrent.TimeUnit.SECONDS);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                            throw new BadCredentialsException("x");
                        });
                    } catch (TooManyLoginAttemptsException e) {
                        blocked.incrementAndGet();
                        allBlocked.countDown();
                    } catch (BadCredentialsException expected) {
                        // Senha incorreta.
                    }
                });
            }
        }
        assertThat(checked).hasValue(3);
        assertThat(blocked).hasValue(17);
    }
}
