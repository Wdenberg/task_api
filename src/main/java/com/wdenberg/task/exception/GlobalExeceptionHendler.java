package com.wdenberg.task.exception;


import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import org.springframework.web.multipart.MaxUploadSizeExceededException;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExeceptionHendler  {

    public record ErroResponse(
            Instant timestamp,
            int staus,
            String error,
            Object message
    ){ }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ProblemDetail uploadTooLarge() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.PAYLOAD_TOO_LARGE, "O arquivo deve ter no máximo 15 MB.");
    }

    @ExceptionHandler(TooManyLoginAttemptsException.class)
    public ResponseEntity<ProblemDetail> tooManyLoginAttempts(TooManyLoginAttemptsException exception) {
        long minutes = Math.ceilDiv(exception.getRetryAfterSeconds(), 60L);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(exception.getRetryAfterSeconds()))
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS,
                        "Muitas tentativas de login. Tente novamente em " + minutes
                                + (minutes == 1 ? " minuto." : " minutos.")));
    }

    @ExceptionHandler(TaskNotFoundException.class)
    public ResponseEntity<ErroResponse> hendeleTaskNotFund(TaskNotFoundException exception){
        ErroResponse error  = new ErroResponse(
                Instant.now(),
                HttpStatus.NOT_FOUND.value(),
                "Not Found",
                exception.getMessage()
        );
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErroResponse> hendleValidationErros(MethodArgumentNotValidException exception){
        Map<String, String> errors = new HashMap<>();
        for(FieldError fieldError : exception.getBindingResult().getFieldErrors()){
            errors.put(fieldError.getField(), fieldError.getDefaultMessage());
        }
        ErroResponse error = new ErroResponse(
                Instant.now(),
                HttpStatus.BAD_REQUEST.value(),
                "Validation Error",
                errors
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
    }
}

/*
{
    "timestamp": "2025-07-20T15:30:20Z",
    "status": 404,
    "error": "Not Found",
    "message": "Task não encontrada"
}

{
    "timestamp": "2025-07-20T15:40:22Z",
    "status": 400,
    "error": "Validation Error",
    "message": {
        "titulo": "não pode estar em branco",
        "prioridade": "não pode ser nulo"
    }
}

 */