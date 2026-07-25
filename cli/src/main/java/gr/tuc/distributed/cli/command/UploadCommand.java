package gr.tuc.distributed.cli.command;

import gr.tuc.distributed.cli.api.ApiClient;
import gr.tuc.distributed.cli.api.ApiException;
import gr.tuc.distributed.cli.config.Session;
import gr.tuc.distributed.cli.config.SessionStore;
import gr.tuc.distributed.cli.util.Out;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;

/**
 * Uploads files to the platform storage.
 *
 * Has two subcommands — "upload data" for input files and "upload code" for
 * JAR files containing the Mapper and Reducer implementations. After a
 * successful upload, the file ID is saved in the session so "mr submit"
 * can reuse it without you having to copy-paste the ID.
 */
@Command(name = "upload",
         description = "Upload files to the platform.",
         subcommands = {
             UploadCommand.DataSubcommand.class,
             UploadCommand.CodeSubcommand.class
         })
public class UploadCommand implements Callable<Integer> {

    @Override
    public Integer call() {
        // this runs when the user types just "upload" with no subcommand
        Out.info("Usage:  mr upload data <file>\n        mr upload code <file.jar>");
        return 0;
    }

    // ── upload data ────────────────────────────────────────────────────

    @Command(name = "data", description = "Upload an input data file.")
    static class DataSubcommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<file>", description = "Path to the data file.")
        Path file;

        @Override
        public Integer call() {
            return doUpload(file, "data");
        }
    }

    // ── upload code ────────────────────────────────────────────────────

    @Command(name = "code", description = "Upload a JAR containing Mapper/Reducer.")
    static class CodeSubcommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<file.jar>", description = "Path to the JAR.")
        Path file;

        @Override
        public Integer call() {
            return doUpload(file, "code");
        }
    }

    // ── shared upload logic ────────────────────────────────────────────

    /**
     * Does the actual upload for both data and code files.
     * Saves the returned file ID to the session so "mr submit" can use it
     * without the user having to specify --data or --code explicitly.
     */
    static int doUpload(Path file, String type) {
        if (!Files.exists(file)) {
            Out.err("File not found: " + file);
            return 1;
        }

        Session s = SessionStore.require();
        Out.print("Uploading " + file.getFileName() + "… "); // no newline — we'll add one after

        try {
            var api = new ApiClient();
            var resp = type.equals("data")
                    ? api.uploadData(s.baseUrl, s.token, file)
                    : api.uploadCode(s.baseUrl, s.token, file);

            String id = resp.resolvedId();

            // cache the file ID in the session for use by "mr submit" and "mr run"
            if (type.equals("data")) s.lastDataId = id;
            else                     s.lastCodeId = id;
            SessionStore.save(s);

            Out.println(""); // finish the "Uploading…" line
            Out.ok(type.equals("data") ? "Data uploaded" : "Code uploaded");
            Out.info("  ID: " + id);
            return 0;
        } catch (ApiException e) {
            Out.println("");
            Out.err("Upload failed (" + e.getStatusCode() + "): " + e.getMessage());
            return 1;
        } catch (Exception e) {
            Out.println("");
            Out.err("Error: " + e.getMessage());
            return 1;
        }
    }
}
