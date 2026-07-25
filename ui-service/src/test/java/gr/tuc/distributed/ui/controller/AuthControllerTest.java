package gr.tuc.distributed.ui.controller;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import gr.tuc.distributed.ui.client.KeycloakAdminClient;
import gr.tuc.distributed.ui.service.LoginProtectionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthControllerTest {

    private final KeycloakAdminClient keycloakAdmin = mock(KeycloakAdminClient.class);
    private final LoginProtectionService loginProtectionService = mock(LoginProtectionService.class);
    private final AuthController controller = new AuthController(keycloakAdmin, loginProtectionService);

    private HttpServer server;
    private ExecutorService executorService;
    private String tokenUri;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(controller, "clientId", "mapreduce-cli");
        RequestContextHolder.resetRequestAttributes();
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
        if (server != null) {
            server.stop(0);
        }
        if (executorService != null) {
            executorService.shutdownNow();
        }
    }

    @Test
    void loginReturnsTokensAndRecordsSuccess() throws Exception {
        AtomicReference<String> bodyCapture = new AtomicReference<>();
        CountDownLatch requestSeen = new CountDownLatch(1);
        startTokenServer("{" +
                "\"access_token\":\"access-123\"," +
                "\"refresh_token\":\"refresh-456\"," +
                "\"expires_in\":300}", bodyCapture, requestSeen);

        ReflectionTestUtils.setField(controller, "tokenUri", tokenUri);
        when(loginProtectionService.beforeAttempt("alice", "10.0.0.7"))
                .thenReturn(new LoginProtectionService.LoginDecision(false, 0L, 0L));
        when(loginProtectionService.resolveClientIp(any())).thenReturn("10.0.0.7");

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.7");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        AuthController.LoginRequest login = new AuthController.LoginRequest();
        login.setUsername("alice");
        login.setPassword("secret123");

        var response = controller.login(login);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        Map<?, ?> body = (Map<?, ?>) response.getBody();
        assertEquals("access-123", body.get("access_token"));
        assertEquals("refresh-456", body.get("refresh_token"));
        assertEquals(300, body.get("expires_in"));
        assertTrue(requestSeen.await(1, TimeUnit.SECONDS));
        assertTrue(bodyCapture.get().contains("grant_type=password"));
        assertTrue(bodyCapture.get().contains("client_id=mapreduce-cli"));
        assertTrue(bodyCapture.get().contains("username=alice"));
        assertTrue(bodyCapture.get().contains("password=secret123"));
        verify(loginProtectionService).recordSuccess("alice", "10.0.0.7");
        verify(loginProtectionService, never()).recordFailure("alice", "10.0.0.7");
    }

    @Test
    void loginRejectsBlockedAttemptWithoutCallingKeycloak() {
        when(loginProtectionService.beforeAttempt("alice", "10.0.0.7"))
                .thenReturn(new LoginProtectionService.LoginDecision(true, 42L, 0L));
        when(loginProtectionService.resolveClientIp(any())).thenReturn("10.0.0.7");

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.7");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        AuthController.LoginRequest login = new AuthController.LoginRequest();
        login.setUsername("alice");
        login.setPassword("secret123");

        var response = controller.login(login);

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, response.getStatusCode());
        Map<?, ?> body = (Map<?, ?>) response.getBody();
        assertEquals("Too many failed login attempts. Try again later.", body.get("error"));
        assertEquals(42L, body.get("retry_after_seconds"));
        verify(loginProtectionService, never()).recordSuccess(any(), any());
        verify(loginProtectionService, never()).recordFailure(any(), any());
    }

    @Test
    void refreshReturnsNewTokens() throws Exception {
        AtomicReference<String> bodyCapture = new AtomicReference<>();
        CountDownLatch requestSeen = new CountDownLatch(1);
        startTokenServer("{" +
                "\"access_token\":\"access-new\"," +
                "\"refresh_token\":\"refresh-new\"," +
                "\"expires_in\":180}", bodyCapture, requestSeen);

        ReflectionTestUtils.setField(controller, "tokenUri", tokenUri);

        AuthController.RefreshRequest refresh = new AuthController.RefreshRequest();
        refresh.setRefreshToken("refresh-456");

        var response = controller.refresh(refresh);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        Map<?, ?> body = (Map<?, ?>) response.getBody();
        assertEquals("access-new", body.get("access_token"));
        assertEquals("refresh-new", body.get("refresh_token"));
        assertEquals(180, body.get("expires_in"));
        assertTrue(requestSeen.await(1, TimeUnit.SECONDS));
        assertTrue(bodyCapture.get().contains("grant_type=refresh_token"));
        assertTrue(bodyCapture.get().contains("refresh_token=refresh-456"));
    }

    @Test
    void checkUsernameNormalizesInput() {
        when(keycloakAdmin.isUsernameAvailable("alice")).thenReturn(true);

        var response = controller.checkUsername("  ALICE  ");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(Boolean.TRUE, response.getBody().get("available"));
        verify(keycloakAdmin).isUsernameAvailable("alice");
    }

    @Test
    void registerMapsUsernameConflictToHttp409() {
        doThrow(new KeycloakAdminClient.UsernameConflictException("alice"))
                .when(keycloakAdmin).createUser("alice", "secret123", "alice@example.com", "", "");

        AuthController.RegisterRequest register = new AuthController.RegisterRequest();
        register.setUsername(" Alice ");
        register.setPassword("secret123");
        register.setEmail("alice@example.com");

        var response = controller.register(register);

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        Map<?, ?> body = (Map<?, ?>) response.getBody();
        assertEquals("Username is already taken", body.get("error"));
        verify(keycloakAdmin).createUser("alice", "secret123", "alice@example.com", "", "");
    }

    private void startTokenServer(String responseBody, AtomicReference<String> bodyCapture, CountDownLatch requestSeen) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/token", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                bodyCapture.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                requestSeen.countDown();
                byte[] responseBytes = responseBody.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, responseBytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(responseBytes);
                }
            }
        });
        executorService = Executors.newSingleThreadExecutor();
        server.setExecutor(executorService);
        server.start();
        tokenUri = "http://localhost:" + server.getAddress().getPort() + "/token";
    }
}