package com.example.personal_management_app.feedback.core.exception;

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
@RestControllerAdvice(basePackages = "com.example.personal_management_app.feedback")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class FeedbackSpecificExceptionHandler {

    @ExceptionHandler(FeedbackNotFoundException.class)
    public ResponseEntity<RestApiResponse<Void>> handleNotFound(FeedbackNotFoundException ex, WebRequest request) {
        log.debug("Feedback not found: {}", ex.getMessage());
        return RestApiResponse.notFound(HttpRequestUtils.getRequestPath(request), ex.getMessage());
    }

    @ExceptionHandler(FeedbackAccessDeniedException.class)
    public ResponseEntity<RestApiResponse<Void>> handleAccessDenied(FeedbackAccessDeniedException ex, WebRequest request) {
        return RestApiResponse.forbidden(HttpRequestUtils.getRequestPath(request), ex.getMessage());
    }

    @ExceptionHandler(FeedbackDomainException.class)
    public ResponseEntity<RestApiResponse<Void>> handleDomain(FeedbackDomainException ex, WebRequest request) {
        return RestApiResponse.badRequest(HttpRequestUtils.getRequestPath(request), ex.getMessage());
    }
}
