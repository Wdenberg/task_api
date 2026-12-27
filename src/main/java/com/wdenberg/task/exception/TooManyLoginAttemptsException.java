package com.wdenberg.task.exception;

import lombok.Getter;

import java.time.Duration;

@Getter
public class TooManyLoginAttemptsException extends RuntimeException {
    private final long retryAfterSeconds;

    public TooManyLoginAttemptsException(Duration remaining) {
        super("Muitas tentativas de login");
        retryAfterSeconds = Math.max(1, remaining.toSeconds());
    }
}
