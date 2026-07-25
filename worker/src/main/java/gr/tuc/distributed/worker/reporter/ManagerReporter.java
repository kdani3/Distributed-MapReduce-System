package gr.tuc.distributed.worker.reporter;

import gr.tuc.distributed.common.dto.TaskStatusUpdate;
import gr.tuc.distributed.common.enums.TaskStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.UUID;

/**
 * sends task status updates and heartbeats back to the Manager Service.
 */
@Component
@Slf4j
public class ManagerReporter {

    private final RestClient restClient;
    private final UUID taskId;

    public ManagerReporter(
            @Value("${worker.manager-url}") String managerUrl,
            @Value("${worker.task-id}") String taskId) {
        this.restClient = RestClient.builder().baseUrl(managerUrl).build();
        this.taskId = UUID.fromString(taskId);
    }

    public void reportCompleted(String outputLocation) {
        TaskStatusUpdate update = new TaskStatusUpdate();
        update.setStatus(TaskStatus.COMPLETED);
        update.setOutputLocation(outputLocation);
        post(update);
        log.info("Reported COMPLETED to Manager. Output: {}", outputLocation);
    }

    public void reportFailed(String errorMessage) {
        TaskStatusUpdate update = new TaskStatusUpdate();
        update.setStatus(TaskStatus.FAILED);
        update.setErrorMessage(errorMessage);
        post(update);
        log.error("Reported FAILED to Manager: {}", errorMessage);
    }

    public void reportInProgress() {
        TaskStatusUpdate update = new TaskStatusUpdate();
        update.setStatus(TaskStatus.IN_PROGRESS);
        post(update);
    }
   
    public void sendHeartbeat() {
        try {
            restClient.post()
                    .uri("/internal/tasks/{id}/heartbeat", taskId)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception e) {
            log.warn("Heartbeat failed: {}", e.getMessage());
        }
    }

    private void post(TaskStatusUpdate update) {
        restClient.post()
                .uri("/internal/tasks/{id}/status", taskId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(update)
                .retrieve()
                .toBodilessEntity();
    }
}
