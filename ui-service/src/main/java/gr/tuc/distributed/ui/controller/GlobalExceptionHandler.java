package gr.tuc.distributed.ui.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import gr.tuc.distributed.ui.client.KeycloakAdminClient;

import java.util.Map;

/**
 * Translates upstream HTTP errors from the Manager Service into
 * proper responses so Spring Security's /error redirect is avoided.
 */
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadInput(IllegalArgumentException ex) {
        return ResponseEntity.badRequest()
                .body(Map.of("error", ex.getMessage() != null ? ex.getMessage() : "Invalid request"));
    }

    @ExceptionHandler(HttpClientErrorException.class)
    public ResponseEntity<Map<String, String>> handleClientError(HttpClientErrorException ex) {
        log.warn("Manager returned client error: {} {}", ex.getStatusCode(), ex.getMessage());
        return ResponseEntity.status(ex.getStatusCode())
                .body(Map.of("error", ex.getStatusText()));
    }

    @ExceptionHandler(HttpServerErrorException.class)
    public ResponseEntity<Map<String, String>> handleServerError(HttpServerErrorException ex) {
        log.error("Manager returned server error: {} {}", ex.getStatusCode(), ex.getMessage());
        return ResponseEntity.status(ex.getStatusCode())
                .body(Map.of("error", "Upstream service error"));
    }

    @ExceptionHandler(ResourceAccessException.class)
    public ResponseEntity<Map<String, String>> handleUpstreamUnavailable(ResourceAccessException ex) {
        log.error("Manager service unreachable: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of(
                        "error", "Manager service is unreachable",
                        "details", "Set MANAGER_BASE_URL to a reachable manager endpoint or start the manager service."
                ));
    }

    @ExceptionHandler(KeycloakAdminClient.KeycloakUnavailableException.class)
    public ResponseEntity<Map<String, String>> handleKeycloakUnavailable(KeycloakAdminClient.KeycloakUnavailableException ex) {
        log.error("Keycloak service unreachable: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of(
                        "error", "Keycloak service is unreachable",
                        "details", "Set KEYCLOAK_ISSUER_URI and KEYCLOAK_ADMIN_URL to a reachable Keycloak endpoint, or make sure the local Keycloak port-forward / cluster is up."
                ));
    }
}
