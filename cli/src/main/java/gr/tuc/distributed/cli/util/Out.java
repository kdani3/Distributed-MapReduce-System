package gr.tuc.distributed.cli.util;

/**
 * Utility class for printing styled output to the terminal.
 *
 * Uses ANSI escape codes to add colors, bold, and dim text. We only enable
 * them when there's an actual terminal attached (System.console() != null)
 * because if the output is piped to a file or another program, the escape
 * codes would show up as garbage characters. We also skip them on Windows
 * since the classic Windows console doesn't support ANSI without extra config.
 *
 * All methods are static — this is just a collection of print helpers,
 * not something you'd instantiate.
 */
public final class Out {

    // detect at startup whether we should emit ANSI codes
    // System.console() is null when stdout is piped/redirected
    private static final boolean ANSI = System.console() != null
            && !System.getProperty("os.name", "").toLowerCase().contains("win");

    // private constructor — prevents anyone from doing "new Out()"
    private Out() {}

    // green checkmark — used for successful operations
    public static void ok(String msg)   { println(ansi("\u001B[32m") + "✓ " + msg + ansi("\u001B[0m")); }

    // red X — goes to stderr so it doesn't mix into piped output
    public static void err(String msg)  { System.err.println(ansi("\u001B[31m") + "✗ " + msg + ansi("\u001B[0m")); }

    // yellow ! — for things that aren't errors but the user should notice
    public static void warn(String msg) { println(ansi("\u001B[33m") + "! " + msg + ansi("\u001B[0m")); }

    // plain text — for general informational output
    public static void info(String msg) { println(msg); }

    // dim/grey text — for secondary details that don't need to stand out
    public static void dim(String msg)  { println(ansi("\u001B[2m") + msg + ansi("\u001B[0m")); }

    // bold text — for headings and job IDs
    public static void bold(String msg) { println(ansi("\u001B[1m") + msg + ansi("\u001B[0m")); }

    public static void println(String msg) { System.out.println(msg); }

    // print without newline — used for upload progress like "Uploading file.txt… "
    public static void print(String msg)   { System.out.print(msg); System.out.flush(); }

    // prints a horizontal divider line using the box-drawing character ─
    public static void hr(int width) {
        println(ansi("\u001B[2m") + "─".repeat(width) + ansi("\u001B[0m"));
    }

    // returns the ANSI escape code only if supported, otherwise an empty string
    // this way we can always call ansi() without checking the flag everywhere
    private static String ansi(String code) { return ANSI ? code : ""; }

    /**
     * Builds a filled-block bar chart segment for the results table.
     *
     * pct is 0–100 and width is the max bar length in characters.
     * Used to visually show relative frequency next to word counts.
     * e.g. pct=50, width=30 → 15 filled block characters (███████████████)
     */
    public static String bar(int pct, int width) {
        int filled = (int) Math.round(pct / 100.0 * width);
        return "█".repeat(filled);
    }
}
