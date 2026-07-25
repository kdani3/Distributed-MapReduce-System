package gr.tuc.distributed.cli.command;

import gr.tuc.distributed.cli.api.ApiClient;
import gr.tuc.distributed.cli.api.ApiException;
import gr.tuc.distributed.cli.config.Session;
import gr.tuc.distributed.cli.config.SessionStore;
import gr.tuc.distributed.cli.util.Out;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.util.concurrent.Callable;

/**
 * Cancels a running job.
 *
 * Asks for confirmation before sending the cancel request unless --yes is
 * passed. If the job is already in a terminal state (COMPLETED, FAILED,
 * CANCELLED), the server returns 409 and we show a specific message
 * instead of a generic error.
 */
@Command(name = "cancel", description = "Cancel a running job.")
public class CancelCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<jobId>", description = "Job UUID.")
    String jobId;

    // --yes skips the "are you sure?" prompt — useful for scripts
    @Option(names = {"--yes", "-y"}, description = "Skip confirmation prompt.")
    boolean yes;

    @Override
    public Integer call() {
        if (!yes) {
            var console = System.console();
            // if there's no console (e.g. piped input), default to confirming automatically
            String answer = console != null
                    ? console.readLine("Cancel job %s? [y/N] ", jobId)
                    : "y";
            if (answer == null || !answer.trim().equalsIgnoreCase("y")) {
                Out.info("Aborted.");
                return 0;
            }
        }

        Session s = SessionStore.require();
        
        try {
            new ApiClient().cancelJob(s.baseUrl, s.token, jobId);
            Out.ok("Job cancelled.");
            return 0;
        } catch (ApiException e) {
            if (e.getStatusCode() == 409) {
                // 409 conflict means the job is already done, not really an error
                Out.warn("Job is already in a terminal state.");
            } else {
                Out.err("Cancel failed: " + e.getMessage());
            }
            return 1;
        }
    }
}
