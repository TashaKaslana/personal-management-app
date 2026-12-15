package com.example.personal_management_app.media.core.exception;

import com.example.personal_management_app.core.responses.RestApiResponse;
import com.example.personal_management_app.core.utils.HttpRequestUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

@Slf4j
@RestControllerAdvice(basePackages = "com.example.personal_management_app.media")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class MediaSpecificExceptionHandler {

    @ExceptionHandler(MediaNotFoundException.class)
    public ResponseEntity<RestApiResponse<Void>> handleNotFound(MediaNotFoundException ex, WebRequest request) {
        log.debug("Media not found: {}", ex.getMessage());
        return RestApiResponse.notFound(HttpRequestUtils.getRequestPath(request), ex.getMessage());
    }

    @ExceptionHandler(MediaAccessDeniedException.class)
    public ResponseEntity<RestApiResponse<Void>> handleAccessDenied(MediaAccessDeniedException ex, WebRequest request) {
        return RestApiResponse.forbidden(HttpRequestUtils.getRequestPath(request), ex.getMessage());
    }

    @ExceptionHandler(MediaNotReadyException.class)
    public ResponseEntity<RestApiResponse<Void>> handleNotReady(MediaNotReadyException ex, WebRequest request) {
        return RestApiResponse.conflict(HttpRequestUtils.getRequestPath(request), ex.getMessage());
    }

    @ExceptionHandler(MediaStorageUnavailableException.class)
    public ResponseEntity<RestApiResponse<Void>> handleStorageUnavailable(MediaStorageUnavailableException ex,
                                                                          WebRequest request) {
        log.warn("Media storage unavailable: {}", ex.getMessage());
        return RestApiResponse.serviceUnavailable(HttpRequestUtils.getRequestPath(request), ex.getMessage());
    }

    @ExceptionHandler(MediaValidationException.class)
    public ResponseEntity<RestApiResponse<Void>> handleValidation(MediaValidationException ex, WebRequest request) {
        return RestApiResponse.badRequest(HttpRequestUtils.getRequestPath(request), ex.getMessage());
    }

    @ExceptionHandler(MediaDomainException.class)
    public ResponseEntity<RestApiResponse<Void>> handleDomain(MediaDomainException ex, WebRequest request) {
        return RestApiResponse.badRequest(HttpRequestUtils.getRequestPath(request), ex.getMessage());
    }
}
