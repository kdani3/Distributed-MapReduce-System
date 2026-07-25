package gr.tuc.distributed.cli.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties; // skip unknown JSON fields in responses
import com.fasterxml.jackson.core.type.TypeReference;        // needed to deserialize generic types like List<JobStatus>
import com.fasterxml.jackson.databind.ObjectMapper;          // Jackson — converts between JSON strings and Java objects
import gr.tuc.distributed.cli.util.MultipartBodyPublisher;  // our custom multipart builder for file uploads

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;            // encodes special characters in URL query params (spaces → %20, etc.)
import java.net.http.HttpClient;       // Java 11+ built-in HTTP client — no external dependency needed
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Handles all HTTP communication with the UI service backend.
 *
 * Every public method corresponds to one API endpoint. Methods either return
 * a typed response object or throw ApiException on failure (HTTP 4xx/5xx or
 * network errors). No picocli or UI logic lives here — this is purely the
 * HTTP layer.
 *
 * We use Java's built-in HttpClient (added in Java 11) so we don't need
 * any extra HTTP library as a dependency.
 */
public class ApiClient {

    // one shared HTTP client — it manages the connection pool internally so reusing it is more efficient
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10)) // fail fast if the server is unreachable
            .build();

    // one shared ObjectMapper — it's thread-safe and expensive to create
    private static final ObjectMapper MAPPER = new ObjectMapper();

    // ── Response DTOs ────────────────────────────────────────────────────
    // These records map directly to the JSON the server sends back.
    // @JsonIgnoreProperties lets us add new fields on the server without breaking the CLI.

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LoginResponse(String access_token, long expires_in) {}

    // the server might return "id" or "fileId" depending on the endpoint, so we handle both
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FileUploadResponse(String id, String fileId) {
        public String resolvedId() { return id != null ? id : fileId; }
    }

    // full job status — outputUrls are only present when the job is COMPLETED
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record JobStatus(
            String jobId,
            String status,
            String errorMessage,
            List<String> outputUrls,
            String createdAt,
            String updatedAt) {}

    // ── Auth ─────────────────────────────────────────────────────────────

    // logs in and returns the JWT token + expiry
    public LoginResponse login(String baseUrl, String username, String password) {
        // we ignore the grant_type form body variable since the server expects JSON
        String body = "grant_type=password"
                + "&username=" + encode(username)
                + "&password=" + encode(password);
        var req = jsonReq(baseUrl + "/api/auth/token")
                .POST(HttpRequest.BodyPublishers.ofString(
                        MAPPER.createObjectNode()
                                .put("username", username)
                                .put("password", password)
                                .toString()))
                .header("Content-Type", "application/json")
                .build();
        return send(req, LoginResponse.class);
    }

    // checks if a username is already taken — called during registration before submitting
    public boolean isUsernameAvailable(String baseUrl, String username) {
        var req = get(baseUrl + "/api/auth/check-username?username=" + encode(username));
        Map<?, ?> resp = send(req, Map.class);
        return Boolean.TRUE.equals(resp.get("available"));
    }

    // registers a new account — server returns 409 if the username is taken
    public void register(String baseUrl, String username, String password,
                         String email, String firstName, String lastName) {
        var req = jsonReq(baseUrl + "/api/auth/register")
                .POST(HttpRequest.BodyPublishers.ofString(
                        MAPPER.createObjectNode()
                                .put("username", username)
                                .put("password", password)
                                .put("email", email)
                                .put("firstName", firstName)
                                .put("lastName", lastName)
                                .toString()))
                .header("Content-Type", "application/json")
                .build();
        send(req, Map.class); // we don't care about the response body, just that it succeeded
    }

    // ── File uploads ─────────────────────────────────────────────────────

    // uploads a data file and returns the assigned file ID
    public FileUploadResponse uploadData(String baseUrl, String token, Path file) throws IOException {
        return uploadFile(baseUrl + "/api/v1/data", token, file);
    }

    // uploads a code JAR and returns the assigned file ID
    public FileUploadResponse uploadCode(String baseUrl, String token, Path file) throws IOException {
        return uploadFile(baseUrl + "/api/v1/code", token, file);
    }

    // shared upload logic — builds a multipart/form-data request and sends it
    private FileUploadResponse uploadFile(String url, String token, Path file) throws IOException {
        // boundary is a unique string that separates parts in the multipart body
        String boundary = "----MRBoundary" + System.currentTimeMillis();
        var publisher = new MultipartBodyPublisher(boundary, "file", file);
        var req = HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(publisher)
                .build();
        return send(req, FileUploadResponse.class);
    }

    // ── Jobs ─────────────────────────────────────────────────────────────

    // submits a new job and returns the assigned job UUID
    public String submitJob(String baseUrl, String token,
                            String dataId, String codeId, int reducers) {
        var req = jsonReq(baseUrl + "/api/v1/jobs")
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(
                        MAPPER.createObjectNode()
                                .put("dataId", dataId)
                                .put("codeId", codeId)
                                .put("numReducers", reducers)
                                .toString()))
                .header("Content-Type", "application/json")
                .build();
        Map<?, ?> resp = send(req, Map.class);
        return (String) resp.get("jobId");
    }

    // returns all jobs for the logged-in user, newest last
    public List<JobStatus> listJobs(String baseUrl, String token) {
        var req = get(baseUrl + "/api/v1/jobs", token);
        // TypeReference is needed here because Java erases generic types at runtime,
        // so we can't just pass List<JobStatus>.class — we need this wrapper
        return send(req, new TypeReference<>() {});
    }

    // returns the current status of a single job
    public JobStatus getJobStatus(String baseUrl, String token, String jobId) {
        var req = get(baseUrl + "/api/v1/jobs/" + jobId, token);
        return send(req, JobStatus.class);
    }

    // sends a DELETE request to cancel a running job
    public void cancelJob(String baseUrl, String token, String jobId) {
        var req = HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/jobs/" + jobId))
                .header("Authorization", "Bearer " + token)
                .DELETE()
                .build();
        sendRaw(req); // we just care that it succeeded, not about the response body
    }

    // ── Download ─────────────────────────────────────────────────────────

    // downloads a pre-signed URL (from outputUrls) and returns the content as a string
    public String downloadText(String url) {
        var req = HttpRequest.newBuilder(URI.create(url)).GET().build();
        try {
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 300) throw new ApiException(resp.statusCode(), "Download failed");
            return resp.body();
        } catch (IOException | InterruptedException e) {
            throw new ApiException(0, "Network error: " + e.getMessage());
        }
    }

    // ── HTTP helpers ─────────────────────────────────────────────────────

    // builds a plain GET request without auth (used for public endpoints like check-username)
    private HttpRequest get(String url) {
        return HttpRequest.newBuilder(URI.create(url)).GET().build();
    }

    // builds an authenticated GET request
    private HttpRequest get(String url, String token) {
        return HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", "Bearer " + token)
                .GET().build();
    }

    // starts building a JSON request — caller adds method and body
    private HttpRequest.Builder jsonReq(String url) {
        return HttpRequest.newBuilder(URI.create(url));
    }

    // sends a request and deserializes the response body into the given class
    private <T> T send(HttpRequest req, Class<T> type) {
        try {
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 400) {
                String msg = extractError(resp.body());
                throw new ApiException(resp.statusCode(), msg);
            }
            if (type == Map.class || type.isAssignableFrom(Map.class)) {
                //noinspection unchecked
                return (T) MAPPER.readValue(resp.body(), Map.class);
            }
            return MAPPER.readValue(resp.body(), type);
        } catch (ApiException e) {
            throw e; // re-throw as-is, don't wrap it
        } catch (IOException | InterruptedException e) {
            throw new ApiException(0, "Network error: " + e.getMessage());
        }
    }

    // overload for generic types like List<JobStatus> — needs TypeReference instead of Class
    private <T> T send(HttpRequest req, TypeReference<T> type) {
        try {
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 400) {
                throw new ApiException(resp.statusCode(), extractError(resp.body()));
            }
            return MAPPER.readValue(resp.body(), type);
        } catch (ApiException e) {
            throw e;
        } catch (IOException | InterruptedException e) {
            throw new ApiException(0, "Network error: " + e.getMessage());
        }
    }

    // sends a request and only checks the status — used when we don't care about the body
    private void sendRaw(HttpRequest req) {
        try {
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 400) {
                throw new ApiException(resp.statusCode(), extractError(resp.body()));
            }
        } catch (ApiException e) {
            throw e;
        } catch (IOException | InterruptedException e) {
            throw new ApiException(0, "Network error: " + e.getMessage());
        }
    }

    // tries to pull the "error" field out of the response JSON for a cleaner error message
    // falls back to the raw body if parsing fails
    private String extractError(String body) {
        try {
            Map<?, ?> map = MAPPER.readValue(body, Map.class);
            Object err = map.get("error");
            return err != null ? err.toString() : body;
        } catch (Exception e) {
            return body.isEmpty() ? "Unknown error" : body;
        }
    }

    // URL-encodes a string so special characters don't break query parameters
    private String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
