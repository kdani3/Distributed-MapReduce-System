package gr.tuc.distributed.cli.command;

import gr.tuc.distributed.cli.api.ApiClient;
import gr.tuc.distributed.cli.api.ApiException;
import gr.tuc.distributed.cli.config.Session;
import gr.tuc.distributed.cli.config.SessionStore;
import gr.tuc.distributed.cli.util.Out;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.util.concurrent.Callable;

/**
 * Submits a new MapReduce job using previously uploaded files.
 *
 * If --data and --code are not provided, it falls back to the IDs saved
 * in the session after the last "mr upload" — so a typical workflow is
 * just "mr upload data foo.txt", "mr upload code job.jar", then "mr submit".
 */
@Command(name = "submit", description = "Submit a MapReduce job.")
public class SubmitCommand implements Callable<Integer> {

    // optional — if not provided we use the last uploaded ID from the session
    @Option(names = {"--data", "-d"},
            description = "Data file ID (defaults to last uploaded data).")
    String dataId;

    @Option(names = {"--code", "-c"},
            description = "Code JAR ID (defaults to last uploaded code).")
    String codeId;

    @Option(names = {"--reducers", "-r"},
            description = "Number of reducers (default: 2).",
            defaultValue = "2")
    int reducers;

    @Override
    public Integer call() {
        Session s = SessionStore.require();

        // use the explicitly passed ID, or fall back to what's cached in the session
        String resolvedData = dataId != null ? dataId : s.lastDataId;
        String resolvedCode = codeId != null ? codeId : s.lastCodeId;

        if (resolvedData == null) {
            Out.err("No data ID. Upload a file first or pass --data <id>.");
            return 1;
        }
        if (resolvedCode == null) {
            Out.err("No code ID. Upload a JAR first or pass --code <id>.");
            return 1;
        }

        Out.info(String.format("Submitting job  data=%s  code=%s  reducers=%d",
                resolvedData, resolvedCode, reducers));
        try {
            String jobId = new ApiClient().submitJob(s.baseUrl, s.token,
                    resolvedData, resolvedCode, reducers);
            Out.ok("Job submitted");
            Out.info("  ID: " + jobId);
            Out.dim("  Poll status:  mr status " + jobId); // hint so the user knows what to do next
            return 0;
        } catch (ApiException e) {
            Out.err("Submit failed (" + e.getStatusCode() + "): " + e.getMessage());
            return 1;
        }
    }
}
