package gr.tuc.distributed.common.dto;

public enum JobStatus {
    INITIALIZING,
    MAP_PHASE,
    REDUCE_PHASE,
    COMPLETED,
    FAILED,
    CANCELLED
}