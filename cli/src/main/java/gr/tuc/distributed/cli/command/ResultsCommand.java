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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Displays or downloads the output of a completed job.
 *
 * In display mode it downloads all output files, merges them, parses the
 * key-value lines, and renders a table. If the values are all numeric
 * (e.g. word counts), it sorts by count descending and draws a small
 * bar chart showing relative frequency.
 *
 * With --out it skips all that and just saves the raw content to a file.
 * With --top N it limits the table to the N highest-count entries.
 */
@Command(name = "results", description = "View or download job output.")
public class ResultsCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<jobId>", description = "Job UUID.")
    String jobId;

    // if set, save raw output to this file instead of showing the table
    @Option(names = {"--out", "-o"},
            description = "Save raw output to this file instead of displaying.")
    Path outFile;

    // 0 means show all rows
    @Option(names = {"--top", "-n"},
            description = "Show only top N results (default: all).",
            defaultValue = "0")
    int top;

    @Override
    public Integer call() {
        Session s = SessionStore.require();
        var api = new ApiClient();

        // ── Check job is done ──────────────────────────────────────────
        JobStatus js;
        try {
            js = api.getJobStatus(s.baseUrl, s.token, jobId);
        } catch (ApiException e) {
            Out.err("Could not fetch job: " + e.getMessage());
            return 1;
        }

        // results are only available after the job completes
        if (!"COMPLETED".equals(js.status())) {
            Out.warn("Job is " + js.status() + " — results only available when COMPLETED.");
            return 1;
        }

        List<String> urls = js.outputUrls();
        if (urls == null || urls.isEmpty()) {
            Out.warn("No output URLs available for this job.");
            return 1;
        }

        // ── Download all output parts ──────────────────────────────────
        // a job can have multiple output files (one per reducer) — we merge them all
        StringBuilder raw = new StringBuilder();
        for (String url : urls) {
            try {
                raw.append(api.downloadText(url));
            } catch (ApiException e) {
                Out.warn("Could not download " + url + ": " + e.getMessage());
            }
        }

        // ── Save to file (raw mode) ────────────────────────────────────
        if (outFile != null) {
            try {
                Files.writeString(outFile, raw.toString());
                Out.ok("Saved to " + outFile.toAbsolutePath());
                return 0;
            } catch (IOException e) {
                Out.err("Could not write file: " + e.getMessage());
                return 1;
            }
        }

        // ── Parse key-value rows ───────────────────────────────────────
        // output format is "key\tvalue" per line (standard MapReduce output)
        List<long[]> numRows  = new ArrayList<>(); // [index, count] for numeric outputs
        List<String[]> strRows = new ArrayList<>(); // [key, value] for all rows
        boolean allNumeric = true; // will flip to false if any value isn't a number

        for (String line : raw.toString().split("\n")) {
            if (line.isBlank()) continue;
            int tab = line.indexOf('\t');
            String key = tab == -1 ? line : line.substring(0, tab);
            String val = tab == -1 ? "" : line.substring(tab + 1).trim();
            try {
                // try to parse value as a long — if it works, add an entry to numRows too
                numRows.add(new long[]{0, Long.parseLong(val)});
                strRows.add(new String[]{key, val});
                // store the index of this row in strRows so we can reorder later
                numRows.get(numRows.size() - 1)[0] = strRows.size() - 1;
            } catch (NumberFormatException e) {
                allNumeric = false; // at least one value isn't numeric
                strRows.add(new String[]{key, val});
            }
        }

        if (strRows.isEmpty()) {
            Out.warn("No data in output.");
            return 0;
        }

        // ── Sort by count descending (only if all values are numbers) ──
        if (allNumeric) {
            numRows.sort(Comparator.comparingLong((long[] r) -> r[1]).reversed());
            // rebuild strRows in sorted order using the stored index references
            List<String[]> sorted = new ArrayList<>();
            for (long[] nr : numRows) sorted.add(strRows.get((int) nr[0]));
            strRows.clear();
            strRows.addAll(sorted);
        }

        // apply the --top limit if given
        List<String[]> display = top > 0 && top < strRows.size()
                ? strRows.subList(0, top) : strRows;

        // ── Render the table ───────────────────────────────────────────
        // maxVal is the count of the top entry — used to scale the bar chart
        long maxVal = allNumeric ? Long.parseLong(strRows.get(0)[1]) : 1;
        long total  = allNumeric
                ? strRows.stream().mapToLong(r -> Long.parseLong(r[1])).sum()
                : 0;

        // calculate column width based on the longest key in the display set
        int keyWidth = display.stream().mapToInt(r -> r[0].length()).max().orElse(10);
        keyWidth = Math.max(keyWidth, 4); // minimum 4 so the "KEY" header fits
        int barWidth = 30;
        String fmt = "  %-" + keyWidth + "s  %6s  %s";

        Out.println("");
        Out.bold(String.format("Results for job %s", jobId));
        if (allNumeric)
            Out.dim(String.format("  %d unique entries · %,d total", strRows.size(), total));
        Out.println("");
        Out.dim(String.format(fmt, "KEY", "COUNT", "FREQUENCY"));
        Out.hr(keyWidth + barWidth + 12);

        for (String[] row : display) {
            // bar width is proportional to this entry's count vs the max
            int pct = allNumeric
                    ? (int) Math.round(Long.parseLong(row[1]) * 100.0 / maxVal) : 0;
            String bar = allNumeric ? Out.bar(pct, barWidth) : "";
            Out.println(String.format(fmt, row[0], row[1], bar));
        }

        Out.hr(keyWidth + barWidth + 12);
        if (top > 0 && top < strRows.size())
            Out.dim("  Showing top " + top + " of " + strRows.size()
                    + "  (omit --top to see all)");
        Out.println("");
        return 0;
    }
}
