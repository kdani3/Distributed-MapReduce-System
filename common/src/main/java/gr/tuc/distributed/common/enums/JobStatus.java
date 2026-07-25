package gr.tuc.distributed.common.enums;

public enum JobStatus {
    INITIALIZING,
    MAP_PHASE,
    REDUCE_PHASE,
    COMPLETED,
    FAILED,
    CANCELLED
}
