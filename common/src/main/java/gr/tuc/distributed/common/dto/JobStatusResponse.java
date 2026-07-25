package gr.tuc.distributed.common.dto;

import gr.tuc.distributed.common.enums.JobStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JobStatusResponse {

    private UUID jobId;
    private JobStatus status;
    private List<String> outputUrls;   // non-null only when COMPLETED
    private String errorMessage;       // non-null only when FAILED
    private Instant createdAt;
    private Instant updatedAt;
}
