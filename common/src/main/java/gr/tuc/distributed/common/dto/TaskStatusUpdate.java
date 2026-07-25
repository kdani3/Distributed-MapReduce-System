package gr.tuc.distributed.common.dto;

import gr.tuc.distributed.common.enums.TaskStatus;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class TaskStatusUpdate {

    @NotNull
    private TaskStatus status;

    /** MinIO URL where this task wrote its output (null for heartbeats). */
    private String outputLocation;

    /** Human-readable error message when status == FAILED. */
    private String errorMessage;
}
