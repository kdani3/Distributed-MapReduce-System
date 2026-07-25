package gr.tuc.distributed.worker;

import gr.tuc.distributed.worker.runner.WorkerRunner;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point for Map and Reduce worker pods.
 * Configuration is injected entirely via environment variables set by the
 * Kubernetes Job manifest(@see KubernetesJobLauncher).
 *
 * The process exits with code 0 on success, 1 on failure — Kubernetes
 * uses this to decide whether to retry (backoffLimit).
 */
@SpringBootApplication
@RequiredArgsConstructor
@Slf4j
public class WorkerApplication implements CommandLineRunner {

    private final WorkerRunner workerRunner;

    public static void main(String[] args) {
        System.exit(SpringApplication.exit(SpringApplication.run(WorkerApplication.class, args)));
    }

    @Override
    public void run(String... args) {
        workerRunner.execute();
    }
}
