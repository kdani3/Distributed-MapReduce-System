package gr.tuc.distributed.worker.runner;

import gr.tuc.distributed.common.api.Mapper;
import gr.tuc.distributed.common.api.Reducer;
import gr.tuc.distributed.worker.minio.WorkerMinioClient;
import gr.tuc.distributed.worker.reporter.ManagerReporter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.*;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

/**
 * Core worker logic.
 *
 * Environment contract (set by KubernetesJobLauncher):
 *   TASK_TYPE    — MAP | REDUCE
 *   TASK_ID      — UUID
 *   JOB_ID       — UUID
 *   INPUT_SPLIT  — comma-separated MinIO object keys
 *   CODE_PATH    — MinIO object key of the uploaded .jar
 *   MINIO_*      — connection details
 *   MANAGER_URL  — base URL of Manager Service
 *
 * The .jar must provide implementations of the Mapper / Reducer interfaces
 * registered via Java ServiceLoader (META-INF/services).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class WorkerRunner {

    private final WorkerMinioClient minioClient;
    private final ManagerReporter reporter;

    @Value("${worker.task-type}")
    private String taskType;

    @Value("${worker.task-id}")
    private String taskId;

    @Value("${worker.job-id}")
    private String jobId;

    @Value("${worker.input-split}")
    private String inputSplit;

    @Value("${worker.code-path}")
    private String codePath;

    @Value("${minio.bucket}")
    private String bucket;

    /** interval for sending heartbeats to the Manager (ms). */
    private static final long HEARTBEAT_INTERVAL_MS = 10_000;

    public void execute() {
        ScheduledExecutorService heartbeatExecutor = Executors.newSingleThreadScheduledExecutor();
        heartbeatExecutor.scheduleAtFixedRate(
                reporter::sendHeartbeat, 0, HEARTBEAT_INTERVAL_MS, TimeUnit.MILLISECONDS);

        try {
            reporter.reportInProgress();

            Path workDir = Files.createTempDirectory("worker-" + taskId);
            Path jarPath = workDir.resolve("user-code.jar");

            log.info("Downloading code jar from {}", codePath);
            minioClient.downloadToFile(codePath, jarPath.toString());

            String outputLocation;
            if ("MAP".equalsIgnoreCase(taskType)) {
                outputLocation = runMap(workDir, jarPath);
            } else {
                outputLocation = runReduce(workDir, jarPath);
            }

            reporter.reportCompleted(outputLocation);
        } catch (Exception e) {
            log.error("Worker task {} failed", taskId, e);
            reporter.reportFailed(e.getMessage());
            throw new RuntimeException("Worker failed", e);
        } finally {
            heartbeatExecutor.shutdownNow();
        }
    }

    // ---------------------------------------------------------------
    // Map phase
    // ---------------------------------------------------------------

    private String runMap(Path workDir, Path jarPath) throws Exception {
        List<String> inputKeys = List.of(inputSplit.split(","));
        Map<String, List<String>> intermediate = new TreeMap<>();

        try (URLClassLoader loader = new URLClassLoader(
                new java.net.URL[]{jarPath.toUri().toURL()},
                Thread.currentThread().getContextClassLoader())) {

            Mapper mapper = ServiceLoader.load(Mapper.class, loader)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "No Mapper implementation found in jar"));

            for (String key : inputKeys) {
                log.info("Map: processing {}", key);
                String content = minioClient.downloadAsString(key.trim());

                for (String line : content.split("\n")) {
                    mapper.map(key, line, (k, v) ->
                            intermediate.computeIfAbsent(k, x -> new ArrayList<>()).add(v));
                }
            }
        }

        // Write intermediate results into temp/ in MinIO
        String outputPrefix = "temp/" + jobId + "/map-" + taskId;
        String outputKey = outputPrefix + "/part-0.txt";
        writeIntermediateResults(intermediate, outputPrefix);
        return outputKey;
    }

    // ---------------------------------------------------------------
    // Reduce phase
    // ---------------------------------------------------------------

    private String runReduce(Path workDir, Path jarPath) throws Exception {
        // inputSplit is the prefix under which map outputs were written
        // Download all intermediate objects for our partition
        Map<String, List<String>> grouped = new TreeMap<>();
        List<String> keys = Arrays.asList(inputSplit.split(","));

        for (String key : keys) {
            String content = minioClient.downloadAsString(key.trim());
            for (String line : content.split("\n")) {
                if (line.isBlank()) continue;
                int tab = line.indexOf('\t');
                if (tab == -1) continue;
                String k = line.substring(0, tab);
                String v = line.substring(tab + 1);
                grouped.computeIfAbsent(k, x -> new ArrayList<>()).add(v);
            }
        }

        StringBuilder output = new StringBuilder();

        try (URLClassLoader loader = new URLClassLoader(
                new java.net.URL[]{jarPath.toUri().toURL()},
                Thread.currentThread().getContextClassLoader())) {

            Reducer reducer = ServiceLoader.load(Reducer.class, loader)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "No Reducer implementation found in jar"));

            for (Map.Entry<String, List<String>> entry : grouped.entrySet()) {
                reducer.reduce(entry.getKey(), entry.getValue(),
                        (k, v) -> output.append(k).append('\t').append(v).append('\n'));
            }
        }

        String outputKey = "users/" + extractUserId() + "/results/" + jobId + "/reduce-" + taskId + ".txt";
        minioClient.uploadText(outputKey, output.toString());
        return outputKey;
    }

    // ---------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------

    private void writeIntermediateResults(Map<String, List<String>> intermediate,
                                          String outputPrefix) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, List<String>> entry : intermediate.entrySet()) {
            for (String val : entry.getValue()) {
                sb.append(entry.getKey()).append('\t').append(val).append('\n');
            }
        }
        minioClient.uploadText(outputPrefix + "/part-0.txt", sb.toString());
    }

    /**
     * extracts the user-id segment from the code path convention:
     * "users/{userId}/code/{filename}"
     */
    private String extractUserId() {
        String[] parts = codePath.split("/");
        return parts.length > 1 ? parts[1] : "unknown";
    }
}
