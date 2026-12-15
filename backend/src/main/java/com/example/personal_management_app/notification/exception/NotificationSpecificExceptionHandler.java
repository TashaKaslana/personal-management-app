package com.example.personal_management_app.notification.exception;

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
@RestControllerAdvice(basePackages = "com.example.personal_management_app.notification")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class NotificationSpecificExceptionHandler {

    @ExceptionHandler(NotificationNotFoundException.class)
    public ResponseEntity<RestApiResponse<Void>> handleNotFound(NotificationNotFoundException ex, WebRequest request) {
        log.debug("Notification not found: {}", ex.getMessage());
        return RestApiResponse.notFound(HttpRequestUtils.getRequestPath(request), ex.getMessage());
    }

    @ExceptionHandler(NotificationAccessDeniedException.class)
    public ResponseEntity<RestApiResponse<Void>> handleAccessDenied(NotificationAccessDeniedException ex, WebRequest request) {
        return RestApiResponse.forbidden(HttpRequestUtils.getRequestPath(request), ex.getMessage());
    }

    @ExceptionHandler(NotificationDomainException.class)
    public ResponseEntity<RestApiResponse<Void>> handleDomain(NotificationDomainException ex, WebRequest request) {
        return RestApiResponse.badRequest(HttpRequestUtils.getRequestPath(request), ex.getMessage());
    }
}
