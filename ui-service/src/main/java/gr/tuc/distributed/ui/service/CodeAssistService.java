package gr.tuc.distributed.ui.service;

import gr.tuc.distributed.common.dto.FileUploadResponse;
import gr.tuc.distributed.ui.client.ManagerClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class CodeAssistService {

    private final ManagerClient managerClient;

    public record JarCandidate(
            String candidateId,
            String fileName,
            String relativePath,
            long sizeBytes,
            long lastModifiedEpochMs
    ) {}

    public record BuildResult(
            boolean success,
            int exitCode,
            String command,
            String outputTail,
            long finishedAtEpochMs
    ) {}

    public List<JarCandidate> discoverCandidates() {
        // Automatic local .jar discovery has been disabled for the UI.
        // Returning an empty list to avoid filesystem scanning in UI runtime.
        return List.of();
    }

    public FileUploadResponse uploadDetectedCandidate(String candidateId, String authHeader) throws IOException {
        Path root = workspaceRoot();
        Path file = decodeCandidatePath(candidateId);
        Path normalized = file.normalize();

        if (!normalized.startsWith(root) || !Files.isRegularFile(normalized) || !isCandidateJar(normalized)) {
            throw new IllegalArgumentException("Invalid jar candidate");
        }

        byte[] bytes = Files.readAllBytes(normalized);
        return managerClient.uploadCodeBytes(normalized.getFileName().toString(), bytes, authHeader);
    }

    public BuildResult buildExample(String module) {
        // Disabled: building example modules from the UI is not allowed in this deployment.
        return new BuildResult(false, -1, "", "Building example modules from the UI is disabled. Use CLI or CI to build jars.", Instant.now().toEpochMilli());
    }

    // New: discover Maven modules in the workspace (pom.xml present)
    public record ModuleInfo(
            String name,
            String relativePath,
            boolean hasJar,
            String expectedJar
    ) {}

    public java.util.List<ModuleInfo> discoverModules() {
        // Module discovery is disabled in the UI to avoid scanning and executing builds.
        return List.of();
    }

    public BuildResult buildModule(String moduleRelativePath) {
        return new BuildResult(false, -1, "", "Module builds are disabled in the UI. Use the CLI or CI to build artifacts.", Instant.now().toEpochMilli());
    }

    /**
     * Build module inside a container (Docker or Podman) to sandbox untrusted builds.
     * Returns BuildResult containing tail of output and exit code.
     */
    public BuildResult buildModuleContainerized(String moduleRelativePath, int timeoutMinutes, String memoryLimit, double cpus) {
        return new BuildResult(false, -1, "", "Containerized builds are disabled in the UI.", Instant.now().toEpochMilli());
    }

    public BuildResult buildModuleK8s(String moduleRelativePath, int timeoutMinutes, String memoryLimit, double cpus, String namespace) {
        String enabled = System.getenv("ENABLE_K8S_BUILDS");
        if (enabled == null || !enabled.equalsIgnoreCase("true")) {
            return new BuildResult(false, -1, "", "Kubernetes builds disabled. Set ENABLE_K8S_BUILDS=true.", Instant.now().toEpochMilli());
        }

        Path root = workspaceRoot();
        Path moduleDir = root.resolve(moduleRelativePath).normalize();
        if (!moduleDir.startsWith(root) || !Files.exists(moduleDir.resolve("pom.xml"))) {
            return new BuildResult(false, -1, "", "Module not found: " + moduleRelativePath, Instant.now().toEpochMilli());
        }

        String kubectl = "kubectl";
        // job name
        String jobName = "build-" + moduleDir.getFileName().toString() + "-" + Instant.now().toEpochMilli();

        // format CPU quantity for k8s (e.g. 1 or 500m)
        String cpuQty;
        if (cpus >= 1 && Math.floor(cpus) == cpus) {
            cpuQty = String.valueOf((int) cpus);
        } else {
            cpuQty = String.valueOf((int) (cpus * 1000)) + "m";
        }

        // normalize memory quantity to k8s-friendly form (e.g. 1g -> 1Gi, 512m -> 512Mi)
        String mem = memoryLimit == null ? "" : memoryLimit.trim();
        if (!mem.isEmpty()) {
            String lower = mem.toLowerCase(Locale.ROOT);
            if (lower.matches("^\\d+(\\.\\d+)?g$")) {
                mem = lower.substring(0, lower.length()-1) + "Gi";
            } else if (lower.matches("^\\d+(\\.\\d+)?m$")) {
                mem = lower.substring(0, lower.length()-1) + "Mi";
            }
        }

            // create artifact that the Job will download
            var artifactInfo = createModuleArtifact(moduleRelativePath, null);
            if (artifactInfo == null || !artifactInfo.containsKey("url")) {
                return new BuildResult(false, -1, "", "Failed to create module artifact for k8s build.", Instant.now().toEpochMilli());
            }
            String artifactUrl = artifactInfo.get("url");
            // derive UI base for upload callback
            String uiBase = artifactUrl;
            int apiIdx = uiBase.indexOf("/api/v1");
            if (apiIdx > 0) uiBase = uiBase.substring(0, apiIdx);
            String uploadUrl = uiBase + "/api/v1/code/assist/artifacts/upload-result?module=" + moduleRelativePath;

            String testBuilder = System.getenv("K8S_BUILDER_TEST");
            boolean useTestBuilder = testBuilder != null && testBuilder.equalsIgnoreCase("true");
            String builderImage = useTestBuilder ? "busybox" : "maven:3.9.4-openjdk-21";

            String builderCommand;
            if (useTestBuilder) {
                builderCommand = "[\"sh\", \"-c\", \"echo test; sleep 1\"]";
            } else {
                // script: download artifact, extract, run mvn, upload produced jars back to UI
                String script = "set -e; ";
                script += "curl -fSL '" + artifactUrl + "' -o /workspace/artifact.tar.gz && ";
                script += "tar -xzf /workspace/artifact.tar.gz -C /workspace && ";
                script += "cd /workspace/" + moduleDir.getFileName().toString() + " && ";
                script += "mvn -DskipTests package || true; ";
                script += "for f in $(find target -type f -name '*.jar'); do ";
                script += "  echo uploading $f; ";
                script += "  curl -sS -X POST '" + uploadUrl + "' -F file=@$f || true; ";
                script += "done;";

                // produce JSON array command for kubernetes YAML
                builderCommand = "[\"sh\", \"-c\", \"" + script.replace("\"", "\\\"") + "\"]";
            }

            String yaml = "apiVersion: batch/v1\n" +
                    "kind: Job\n" +
                    "metadata:\n" +
                    "  name: " + jobName + "\n" +
                    "spec:\n" +
                    "  backoffLimit: 0\n" +
                    "  template:\n" +
                    "    spec:\n" +
                    "      restartPolicy: Never\n" +
                    "      containers:\n" +
                    "      - name: builder\n" +
                    "        image: " + builderImage + "\n" +
                    "        command: " + builderCommand + "\n" +
                    "        workingDir: /workspace/" + moduleDir.getFileName().toString() + "\n" +
                    "        volumeMounts:\n" +
                    "        - name: workspace\n" +
                    "          mountPath: /workspace\n" +
                    "        resources:\n" +
                    "          limits:\n" +
                    "            memory: \"" + (mem == null || mem.isBlank() ? memoryLimit : mem) + "\"\n" +
                    "            cpu: \"" + cpuQty + "\"\n" +
                    "      volumes:\n" +
                    "      - name: workspace\n" +
                    "        emptyDir: {}\n";

        Deque<String> tail = new ArrayDeque<>();
        int exit = -1;
        boolean success = false;

        try {
            // apply job
                // write YAML to a temp file for debugging/inspection
                try {
                    Path debugYaml = Files.createTempFile("ui-job-", ".yaml");
                    Files.writeString(debugYaml, yaml, StandardCharsets.UTF_8);
                    tail.addLast("Wrote job yaml to: " + debugYaml.toString());
                } catch (Exception ignored) {}

                ProcessBuilder applyPb = new ProcessBuilder(kubectl, "apply", "-f", "-", "-n", namespace);
                Process apply = applyPb.start();
                try (var os = apply.getOutputStream()) {
                    os.write(yaml.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                }
            boolean applied = apply.waitFor(10, java.util.concurrent.TimeUnit.SECONDS) && apply.exitValue() == 0;
            if (!applied) {
                String err = new String(apply.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
                tail.addLast("Failed to create k8s job: " + err);
                return new BuildResult(false, -1, "kubectl apply", String.join("\n", tail), Instant.now().toEpochMilli());
            }

            // wait for completion
            ProcessBuilder waitPb = new ProcessBuilder(kubectl, "wait", "--for=condition=complete", "job/" + jobName, "-n", namespace, "--timeout=" + timeoutMinutes + "m");
            Process wait = waitPb.start();
            boolean finished = wait.waitFor(timeoutMinutes + 1, java.util.concurrent.TimeUnit.MINUTES);
            if (!finished || wait.exitValue() != 0) {
                tail.addLast("K8s job did not complete within timeout.");
            }

            // get logs
            ProcessBuilder logsPb = new ProcessBuilder(kubectl, "logs", "job/" + jobName, "-n", namespace, "--tail=200");
            Process logs = logsPb.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(logs.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    tail.addLast(line);
                    if (tail.size() > 500) tail.removeFirst();
                }
            }
            if (logs.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)) {
                exit = logs.exitValue();
                success = exit == 0 || tail.stream().anyMatch(l -> l.contains("BUILD SUCCESS"));
            }

            // cleanup job (keep pods for debugging if desired)
            ProcessBuilder delPb = new ProcessBuilder(kubectl, "delete", "job", jobName, "-n", namespace, "--ignore-not-found");
            Process del = delPb.start();
            del.waitFor(10, java.util.concurrent.TimeUnit.SECONDS);

        } catch (Exception e) {
            tail.addLast("K8s build failed: " + e.getMessage());
        }

        String outputTail = String.join("\n", tail);
        return new BuildResult(success, exit, "kubectl job " + jobName, outputTail, Instant.now().toEpochMilli());
    }

    private String detectContainerEngine() {
        try {
            Process p = new ProcessBuilder(List.of("docker", "--version")).start();
            boolean ok = p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0;
            if (ok) return "docker";
        } catch (Exception ignored) {}
        try {
            Process p = new ProcessBuilder(List.of("podman", "--version")).start();
            boolean ok = p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0;
            if (ok) return "podman";
        } catch (Exception ignored) {}
        return null;
    }

    private Path workspaceRoot() {
        return Paths.get(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
    }

    // Artifact management for K8s-based builds
    public java.util.Map<String, String> createModuleArtifact(String moduleRelativePath, String hostHeader) {
        Path root = workspaceRoot();
        Path moduleDir = root.resolve(moduleRelativePath).normalize();
        if (!moduleDir.startsWith(root) || !Files.exists(moduleDir)) return null;

        try {
            Path artifactsDir = root.resolve(".ui-artifacts");
            if (!Files.exists(artifactsDir)) Files.createDirectories(artifactsDir);
            String id = java.util.UUID.randomUUID().toString();
            Path tar = artifactsDir.resolve(id + ".tar.gz");
            // create tar.gz of moduleDir contents
            ProcessBuilder pb = new ProcessBuilder("tar", "-czf", tar.toString(), "-C", moduleDir.getParent().toString(), moduleDir.getFileName().toString());
            pb.directory(root.toFile());
            Process p = pb.start();
            boolean ok = p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0;
            if (!ok) return null;

            String base = System.getenv("UI_BASE_URL");
            if (base == null || base.isBlank()) {
                // fallback to hostHeader if available
                base = "http://" + (hostHeader == null ? "localhost:8080" : hostHeader);
            }
            String url = base + "/api/v1/code/assist/artifacts/" + id;
            return java.util.Map.of("id", id, "url", url, "path", tar.toString());
        } catch (Exception e) {
            return null;
        }
    }

    public Path getArtifactPath(String id) {
        Path root = workspaceRoot();
        Path p = root.resolve(".ui-artifacts").resolve(id + ".tar.gz");
        return Files.exists(p) ? p : null;
    }

    public boolean storeBuildResult(String moduleRelativePath, MultipartFile file) throws IOException {
        Path root = workspaceRoot();
        Path moduleDir = root.resolve(moduleRelativePath).normalize();
        if (!moduleDir.startsWith(root) || !Files.exists(moduleDir)) return false;
        Path targetDir = moduleDir.resolve("target");
        if (!Files.exists(targetDir)) Files.createDirectories(targetDir);
        Path dest = targetDir.resolve(file.getOriginalFilename());
        try (var in = file.getInputStream()) {
            Files.copy(in, dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        return true;
    }

    private void deleteRecursive(Path dir) throws IOException {
        if (dir == null || !Files.exists(dir)) return;
        try (Stream<Path> stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) {}
            });
        }
    }

    private JarCandidate toCandidate(Path root, Path file) {
        long size = safeSize(file);
        long modified = safeModified(file);
        Path relative = root.relativize(file);
        return new JarCandidate(
                encodeCandidatePath(file),
                file.getFileName().toString(),
                relative.toString().replace('\\', '/'),
                size,
                modified
        );
    }

    private boolean isCandidateJar(Path file) {
        String p = file.toString().replace('\\', '/');
        if (!p.endsWith(".jar") || p.endsWith(".jar.original")) {
            return false;
        }
        if (!p.contains("/target/")) {
            return false;
        }
        if (p.contains("/ui-service/target/ui-service-")) {
            return false;
        }
        return true;
    }

    private String encodeCandidatePath(Path file) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(file.toAbsolutePath().normalize().toString().getBytes(StandardCharsets.UTF_8));
    }

    private Path decodeCandidatePath(String candidateId) {
        byte[] decoded = Base64.getUrlDecoder().decode(candidateId);
        String path = new String(decoded, StandardCharsets.UTF_8);
        return Paths.get(path).toAbsolutePath().normalize();
    }

    private long safeSize(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return 0;
        }
    }

    private long safeModified(Path file) {
        try {
            FileTime t = Files.getLastModifiedTime(file);
            return t.toMillis();
        } catch (IOException e) {
            return 0;
        }
    }
}
