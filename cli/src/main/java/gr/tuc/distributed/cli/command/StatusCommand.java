package gr.tuc.distributed.cli.command;

import gr.tuc.distributed.cli.api.ApiClient;
import gr.tuc.distributed.cli.api.ApiClient.JobStatus;
import gr.tuc.distributed.cli.api.ApiException;
import gr.tuc.distributed.cli.config.Session;
import gr.tuc.distributed.cli.config.SessionStore;
import gr.tuc.distributed.cli.util.Out;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.util.concurrent.Callable;

/**
 * Shows the current status of a single job.
 *
 * In default mode it fetches status once and prints it. With --watch N
 * it polls every N seconds and updates a single line on the terminal until
 * the job reaches a terminal state (COMPLETED, FAILED, or CANCELLED).
 */
@Command(name = "status", description = "Show job status.")
public class StatusCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<jobId>", description = "Job UUID.")
    String jobId;

    // 0 means don't watch — just print once and exit
    @Option(names = {"--watch", "-w"},
            description = "Poll every N seconds until terminal state.",
            defaultValue = "0")
    int watchSeconds;

    @Override
    public Integer call() {
        Session s = SessionStore.require();
        var api = new ApiClient();

        try {
            if (watchSeconds > 0) {
                return watch(api, s); // enter the polling loop
            }
            printStatus(api.getJobStatus(s.baseUrl, s.token, jobId));
            return 0;
        } catch (ApiException e) {
            Out.err("Error: " + e.getMessage());
            return 1;
        }
    }

    /**
     * Polls the job status every N seconds, updating the same terminal line
     * using \r to overwrite it. Stops when a terminal state is reached.
     */
    private int watch(ApiClient api, Session s) {
        Out.dim("Watching job " + jobId + " (every " + watchSeconds + "s, Ctrl-C to stop)…");
        while (true) {
            try {
                JobStatus js = api.getJobStatus(s.baseUrl, s.token, jobId);
                String status = js.status() != null ? js.status() : "";

                // \r overwrites the current line instead of printing a new one each time
                System.out.print("\r  Status: " + pad(status, 20));
                System.out.flush();

                if (status.equals("COMPLETED") || status.equals("FAILED") || status.equals("CANCELLED")) {
                    System.out.println(); // move past the status line before printing the full details
                    printStatus(js);
                    return status.equals("COMPLETED") ? 0 : 1;
                }

                Thread.sleep(watchSeconds * 1000L);
            } catch (InterruptedException e) {
                // user pressed Ctrl-C — exit cleanly without an error message
                System.out.println();
                return 0;
            } catch (ApiException e) {
                Out.err("Poll error: " + e.getMessage());
                return 1;
            }
        }
    }

    // prints the full job details in a labeled format
    private void printStatus(JobStatus js) {
        Out.info(String.format("%-10s %s", "Job:",     js.jobId()));
        Out.info(String.format("%-10s %s", "Status:",  js.status()));
        if (js.createdAt() != null)
            Out.info(String.format("%-10s %s", "Created:", shortDate(js.createdAt())));
        if (js.updatedAt() != null)
            Out.info(String.format("%-10s %s", "Updated:", shortDate(js.updatedAt())));
        if (js.errorMessage() != null)
            Out.warn("Error:    " + js.errorMessage());

        // if the job is done, tell the user how to get the results
        if ("COMPLETED".equals(js.status())) {
            int n = js.outputUrls() != null ? js.outputUrls().size() : 0;
            if (n > 0)
                Out.ok(n + " output file(s) ready  →  mr results " + js.jobId());
        }
    }

    // trims an ISO-8601 timestamp to "yyyy-MM-dd HH:mm:ss" for display
    private String shortDate(String iso) {
        return iso.replace("T", " ").substring(0, Math.min(19, iso.length()));
    }

    // pads a string so the \r overwrite always clears the previous (possibly longer) status
    private String pad(String s, int width) {
        return s.length() >= width ? s : s + " ".repeat(width - s.length());
    }
}
