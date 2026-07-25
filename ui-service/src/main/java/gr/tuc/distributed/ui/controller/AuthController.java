package gr.tuc.distributed.ui.controller;

import gr.tuc.distributed.ui.client.KeycloakAdminClient;
import gr.tuc.distributed.ui.service.LoginProtectionService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Slf4j
public class AuthController {

    private final KeycloakAdminClient keycloakAdmin;
    private final LoginProtectionService loginProtectionService;

    @Value("${keycloak.auth.token-uri}")
    private String tokenUri;

    @Value("${keycloak.auth.client-id}")
    private String clientId;

    // ── Login ──────────────────────────────────────────────────────────

    @PostMapping("/token")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest body) {
        HttpServletRequest request = currentRequest();
        LoginProtectionService.LoginDecision decision = loginProtectionService.beforeAttempt(
                body.getUsername(),
                loginProtectionService.resolveClientIp(request)
        );

        if (decision.blocked()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of(
                            "error", "Too many failed login attempts. Try again later.",
                            "retry_after_seconds", decision.retryAfterSeconds()
                    ));
        }

        loginProtectionService.sleepIfNeeded(decision.delayMillis());

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "password");
        form.add("client_id", clientId);
        form.add("username", body.getUsername());
        form.add("password", body.getPassword());

        try {
            Map<?, ?> response = RestClient.create().post()
                    .uri(tokenUri)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(Map.class);

            loginProtectionService.recordSuccess(body.getUsername(), loginProtectionService.resolveClientIp(request));

                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("access_token", response.get("access_token"));
                payload.put("refresh_token", response.get("refresh_token"));
                payload.put("expires_in", response.get("expires_in"));
                return ResponseEntity.ok(payload);
        } catch (RestClientResponseException e) {
            log.warn("Login failed for user '{}': {}", body.getUsername(), e.getStatusCode());
            if (loginProtectionService.isAuthenticationFailureStatus(e.getStatusCode().value())) {
                loginProtectionService.recordFailure(body.getUsername(), loginProtectionService.resolveClientIp(request));
            }
            return ResponseEntity.status(e.getStatusCode())
                    .body(Map.of("error", "Invalid username or password"));
        } catch (ResourceAccessException e) {
            log.error("Keycloak token endpoint unreachable: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of(
                            "error", "Keycloak service is unreachable",
                        "details", "Set KEYCLOAK_ISSUER_URI and KEYCLOAK_ADMIN_URL to a reachable Keycloak endpoint, or ensure the local Keycloak port-forward / cluster is reachable."
                    ));
        }
    }

            @PostMapping("/refresh")
            public ResponseEntity<?> refresh(@RequestBody RefreshRequest body) {
            if (body.getRefreshToken() == null || body.getRefreshToken().isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Refresh token is required"));
            }

            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "refresh_token");
            form.add("client_id", clientId);
            form.add("refresh_token", body.getRefreshToken());

            try {
                Map<?, ?> response = RestClient.create().post()
                    .uri(tokenUri)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(Map.class);

                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("access_token", response.get("access_token"));
                    payload.put("refresh_token", response.get("refresh_token"));
                    payload.put("expires_in", response.get("expires_in"));
                    return ResponseEntity.ok(payload);
            } catch (RestClientResponseException e) {
                log.warn("Session refresh failed: {}", e.getStatusCode());
                return ResponseEntity.status(e.getStatusCode())
                    .body(Map.of("error", "Session refresh failed"));
            } catch (ResourceAccessException e) {
                log.error("Keycloak token refresh endpoint unreachable: {}", e.getMessage());
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of(
                        "error", "Keycloak service is unreachable",
                        "details", "Set KEYCLOAK_ISSUER_URI and KEYCLOAK_ADMIN_URL to a reachable Keycloak endpoint, or ensure the local Keycloak port-forward / cluster is reachable."
                    ));
            }
            }

    // ── Username availability ──────────────────────────────────────────

    @GetMapping("/check-username")
    public ResponseEntity<Map<String, Boolean>> checkUsername(@RequestParam String username) {
        boolean available = keycloakAdmin.isUsernameAvailable(username.trim().toLowerCase());
        return ResponseEntity.ok(Map.of("available", available));
    }

    // ── Register ───────────────────────────────────────────────────────

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody RegisterRequest body) {
        String username  = body.getUsername()  == null ? "" : body.getUsername().trim().toLowerCase();
        String password  = body.getPassword()  == null ? "" : body.getPassword();
        String email     = body.getEmail()     == null ? "" : body.getEmail().trim().toLowerCase();
        String firstName = body.getFirstName() == null ? "" : body.getFirstName().trim();
        String lastName  = body.getLastName()  == null ? "" : body.getLastName().trim();

        if (username.length() < 3) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Username must be at least 3 characters"));
        }
        if (password.length() < 6) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Password must be at least 6 characters"));
        }
        if (email.isEmpty() || !email.contains("@")) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "A valid email is required"));
        }

        try {
            keycloakAdmin.createUser(username, password, email, firstName, lastName);
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(Map.of("message", "Account created"));
        } catch (KeycloakAdminClient.UsernameConflictException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("error", "Username is already taken"));
        } catch (KeycloakAdminClient.RegistrationException e) {
            log.error("Registration error: {}", e.getMessage());
            return ResponseEntity.internalServerError()
                    .body(Map.of("error", e.getMessage()));
        }
    }

    // ── DTOs ───────────────────────────────────────────────────────────

    @Data
    public static class LoginRequest {
        @NotBlank(message = "Username is required")
        private String username;

        @NotBlank(message = "Password is required")
        private String password;
    }

    @Data
    public static class RegisterRequest {
        private String username;
        private String password;
        private String email;
        private String firstName;
        private String lastName;
    }

    @Data
    public static class RefreshRequest {
        private String refreshToken;
    }

    private HttpServletRequest currentRequest() {
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        return attrs != null ? attrs.getRequest() : null;
    }
}
