package gr.tuc.distributed.cli.command;

import gr.tuc.distributed.cli.api.ApiClient;
import gr.tuc.distributed.cli.api.ApiClient.JobStatus;
import gr.tuc.distributed.cli.api.ApiException;
import gr.tuc.distributed.cli.config.Session;
import gr.tuc.distributed.cli.config.SessionStore;
import gr.tuc.distributed.cli.util.Out;
import picocli.CommandLine.Command;

import java.util.List;
import java.util.concurrent.Callable;

/**
 * Lists all jobs submitted by the current user, newest first.
 *
 * Prints a table with the job ID, a human-readable status label,
 * and the creation timestamp. The raw status values from the server
 * (like MAP_PHASE) are mapped to shorter labels for readability.
 */
@Command(name = "jobs", description = "List all your jobs.")
public class JobsCommand implements Callable<Integer> {

    // column widths — kept as constants so the table stays consistent
    private static final int ID_W     = 36; // UUID is always 36 characters
    private static final int STATUS_W = 12;
    private static final int DATE_W   = 19; // "yyyy-MM-dd HH:mm:ss"

    @Override
    public Integer call() {
        Session s = SessionStore.require();
        try {
            List<JobStatus> jobs = new ApiClient().listJobs(s.baseUrl, s.token);

            if (jobs.isEmpty()) {
                Out.info("No jobs yet. Run:  mr submit");
                return 0;
            }

            // print the table header
            String fmt = "%-" + ID_W + "s  %-" + STATUS_W + "s  %s";
            Out.info(String.format(fmt, "JOB ID", "STATUS", "CREATED"));
            Out.hr(ID_W + STATUS_W + DATE_W + 4);

            // iterate in reverse so the newest jobs appear at the top
            for (int i = jobs.size() - 1; i >= 0; i--) {
                JobStatus j = jobs.get(i);
                String status  = j.status()    != null ? j.status()    : "?";
                String created = j.createdAt() != null
                        ? j.createdAt().replace("T", " ").substring(0, Math.min(19, j.createdAt().length()))
                        : "";
                Out.info(String.format(fmt, j.jobId(), statusLabel(status), created));
            }
            return 0;
        } catch (ApiException e) {
            Out.err("Failed: " + e.getMessage());
            return 1;
        }
    }

    // converts internal server status values to shorter, friendlier display strings
    private String statusLabel(String s) {
        return switch (s) {
            case "INITIALIZING" -> "Starting";
            case "MAP_PHASE"    -> "Map";
            case "REDUCE_PHASE" -> "Reduce";
            case "COMPLETED"    -> "Completed";
            case "FAILED"       -> "Failed";
            case "CANCELLED"    -> "Cancelled";
            default -> s; // pass through anything unknown
        };
    }
}
