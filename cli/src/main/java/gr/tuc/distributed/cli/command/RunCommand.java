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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;

/**
 * One-shot convenience command: upload data + upload code + submit + watch.
 *
 * Instead of running four separate commands, you can just do:
 *   mr run data.txt wordcount.jar
 *
 * It uploads both files, submits the job, and then polls the status every
 * N seconds until the job finishes (default 5s). Pass --watch 0 to skip
 * the watching part and get the job ID back immediately.
 */
@Command(name = "run",
         description = "Upload data & code, submit a job, and optionally watch until done.")
public class RunCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<data>",
                description = "Path to the input data file.")
    Path dataFile;

    @Parameters(index = "1", paramLabel = "<code.jar>",
                description = "Path to the JAR containing Mapper/Reducer.")
    Path codeFile;

    @Option(names = {"--reducers", "-r"},
            description = "Number of reducers (default: 2).",
            defaultValue = "2")
    int reducers;

    // default 5s polling — 0 means don't watch, just print the job ID and return
    @Option(names = {"--watch", "-w"},
            description = "Poll every N seconds until terminal state (0 = do not watch).",
            defaultValue = "5")
    int watchSeconds;

    @Override
    public Integer call() {
        // validate that both files exist before making any network calls
        if (!Files.exists(dataFile)) {
            Out.err("Data file not found: " + dataFile);
            return 1;
        }
        if (!Files.exists(codeFile)) {
            Out.err("Code file not found: " + codeFile);
            return 1;
        }

        Session s = SessionStore.require();
        var api = new ApiClient();

        // ── Step 1: upload data ────────────────────────────────────────
        Out.print("Uploading data  " + dataFile.getFileName() + "… ");
        String dataId;
        try {
            var resp = api.uploadData(s.baseUrl, s.token, dataFile);
            dataId = resp.resolvedId();
            s.lastDataId = dataId; // save so "mr submit" can reuse it later
            SessionStore.save(s);
            Out.println("");
            Out.ok("Data uploaded  (id: " + dataId + ")");
        } catch (ApiException e) {
            Out.println("");
            Out.err("Data upload failed: " + e.getMessage());
            return 1;
        } catch (Exception e) {
            Out.println("");
            Out.err("Error: " + e.getMessage());
            return 1;
        }

        // ── Step 2: upload code ────────────────────────────────────────
        Out.print("Uploading code  " + codeFile.getFileName() + "… ");
        String codeId;
        try {
            var resp = api.uploadCode(s.baseUrl, s.token, codeFile);
            codeId = resp.resolvedId();
            s.lastCodeId = codeId;
            SessionStore.save(s);
            Out.println("");
            Out.ok("Code uploaded  (id: " + codeId + ")");
        } catch (ApiException e) {
            Out.println("");
            Out.err("Code upload failed: " + e.getMessage());
            return 1;
        } catch (Exception e) {
            Out.println("");
            Out.err("Error: " + e.getMessage());
            return 1;
        }

        // ── Step 3: submit ─────────────────────────────────────────────
        String jobId;
        try {
            jobId = api.submitJob(s.baseUrl, s.token, dataId, codeId, reducers);
            Out.ok("Job submitted  (id: " + jobId + ")");
        } catch (ApiException e) {
            Out.err("Submit failed: " + e.getMessage());
            return 1;
        }

        // ── Step 4: watch (optional) ───────────────────────────────────
        if (watchSeconds <= 0) {
            // user opted out of watching — just print hints and return
            Out.dim("  Poll status:  mr status " + jobId);
            Out.dim("  Get results:  mr results " + jobId);
            return 0;
        }

        Out.dim("Watching job " + jobId + " (every " + watchSeconds + "s, Ctrl-C to stop)…");
        while (true) {
            try {
                JobStatus js = api.getJobStatus(s.baseUrl, s.token, jobId);
                String status = js.status() != null ? js.status() : "";

                // \r moves the cursor back to the start of the line so we overwrite the previous status
                System.out.print("\r  Status: " + pad(status, 20));
                System.out.flush();

                // check if we've reached a terminal state
                if (status.equals("COMPLETED") || status.equals("FAILED") || status.equals("CANCELLED")) {
                    System.out.println(); // move to a new line after the status update
                    if (status.equals("COMPLETED")) {
                        Out.ok("Job completed.");
                        Out.dim("  Get results:  mr results " + jobId);
                    } else if (status.equals("FAILED")) {
                        Out.err("Job failed." + (js.errorMessage() != null ? " " + js.errorMessage() : ""));
                    } else {
                        Out.warn("Job cancelled.");
                    }
                    return status.equals("COMPLETED") ? 0 : 1;
                }

                Thread.sleep(watchSeconds * 1000L); // wait before polling again
            } catch (InterruptedException e) {
                // Ctrl-C — exit cleanly
                System.out.println();
                return 0;
            } catch (ApiException e) {
                Out.err("Poll error: " + e.getMessage());
                return 1;
            }
        }
    }

    // pads a string to the given width so the \r overwrite clears any leftover characters
    private String pad(String s, int width) {
        return s.length() >= width ? s : s + " ".repeat(width - s.length());
    }
}
