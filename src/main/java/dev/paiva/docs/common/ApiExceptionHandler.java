package dev.paiva.docs.common;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import dev.paiva.docs.auth.AuthExceptions.EmailAlreadyUsedException;
import dev.paiva.docs.auth.AuthExceptions.InvalidCredentialsException;
import dev.paiva.docs.auth.AuthExceptions.InvalidRefreshTokenException;
import dev.paiva.docs.auth.TooManyAttemptsException;
import dev.paiva.docs.document.DocumentExceptions.DocumentNotFoundException;
import dev.paiva.docs.document.DocumentExceptions.FileTooLargeException;
import dev.paiva.docs.document.DocumentExceptions.InvalidFileException;

/**
 * Erros no formato padrão RFC 9457 (application/problem+json), sempre com
 * mensagens genéricas: nada de stack trace, SQL ou detalhes internos na resposta.
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler({ InvalidCredentialsException.class, InvalidRefreshTokenException.class })
    ProblemDetail unauthorized(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
    }

    @ExceptionHandler(EmailAlreadyUsedException.class)
    ProblemDetail conflict(EmailAlreadyUsedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(DocumentNotFoundException.class)
    ProblemDetail notFound(DocumentNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(InvalidFileException.class)
    ProblemDetail invalidFile(InvalidFileException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(FileTooLargeException.class)
    ProblemDetail tooLarge(FileTooLargeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE, e.getMessage());
    }

    @ExceptionHandler(TooManyAttemptsException.class)
    ResponseEntity<ProblemDetail> tooMany(TooManyAttemptsException e) {
        long seconds = Math.max(1, e.getRetryAfter().toSeconds());
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS,
                "Muitas tentativas. Tente de novo mais tarde.");
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(seconds))
                .body(body);
    }
}
