package gr.tuc.distributed.cli;

import gr.tuc.distributed.cli.util.Out; // our own print helper that handles ANSI colors
import picocli.CommandLine;             // picocli is the library that parses and dispatches commands

import java.io.BufferedReader;      // fallback reader when System.console() isn't available (e.g. piped input)
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * Entry point for the MapReduce CLI.
 *
 * Supports two modes:
 *   - Interactive shell: launched with no arguments, stays open and reads commands
 *     one by one until the user types "exit". Useful so you don't have to retype
 *     "java -jar mr.jar" before every command.
 *   - Single-command mode: launched with arguments (e.g. "mr jobs"), runs that
 *     one command and exits. Works just like any normal CLI tool.
 */
public class Main {

    public static void main(String[] args) {
        // if no args are given, drop into the interactive shell
        if (args.length == 0) {
            runShell();
        } else {
            // otherwise just run the single command and exit with its exit code
            int exit = buildCommandLine().execute(args);
            System.exit(exit);
        }
    }

    /**
     * The interactive shell loop.
     * Prints a prompt, reads a line, tokenizes it, and hands it off to picocli.
     * Keeps going until the user types "exit", "quit", or hits Ctrl-D.
     */
    private static void runShell() {
        Out.bold("MapReduce CLI");
        Out.dim("  Type a command to get started, 'help' for the full list, 'exit' to quit.");
        Out.println("");

        CommandLine cl = buildCommandLine();

        // System.console() returns null when stdin is piped or redirected,
        // so we keep a BufferedReader as a fallback
        var console = System.console();
        var reader  = console == null
                ? new BufferedReader(new InputStreamReader(System.in))
                : null;

        while (true) {
            // show the prompt
            if (console != null) {
                console.printf("mr> ");
            } else {
                System.out.print("mr> ");
                System.out.flush(); // make sure the prompt actually shows before we block on read
            }

            String line;
            try {
                line = console != null ? console.readLine() : reader.readLine();
            } catch (IOException e) {
                break;
            }

            // readLine() returns null on Ctrl-D / EOF — treat that as a clean exit
            if (line == null) {
                Out.println("");
                break;
            }

            line = line.trim();

            // skip blank lines and lines starting with # (comment lines)
            if (line.isEmpty() || line.startsWith("#")) continue;

            // check for the various ways a user might want to quit
            if (line.equals("exit") || line.equals("quit") || line.equals("\\q")) {
                Out.println("Bye.");
                break;
            }

            // split the line into tokens and run the command
            cl.execute(tokenize(line));

            // blank line after each command output so it doesn't look cramped
            Out.println("");
        }
    }

    /**
     * Builds the picocli CommandLine with our root command.
     *
     * We set an execution exception handler here so that when a command throws
     * (e.g. "not logged in"), it prints a clean error message instead of
     * dumping a stack trace on the user.
     */
    private static CommandLine buildCommandLine() {
        return new CommandLine(new MapReduceCli())
                .setUsageHelpAutoWidth(true)
                .setExecutionExceptionHandler((ex, commandLine, parseResult) -> {
                    // get the message if there is one, otherwise just use the class name
                    Out.err(ex.getMessage() != null ? ex.getMessage()
                                                    : ex.getClass().getSimpleName());
                    return 1; // non-zero exit code means failure
                });
    }

    /**
     * Splits a line of input into tokens the same way a shell would.
     * Handles single and double quotes so paths with spaces work.
     *
     * Example:  run "my data.txt" code.jar  →  ["run", "my data.txt", "code.jar"]
     */
    static String[] tokenize(String line) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        char inQuote = 0; // tracks whether we're inside a quoted string and which quote char opened it

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);

            if (inQuote != 0) {
                // inside a quoted section — add everything until the matching closing quote
                if (c == inQuote) inQuote = 0; // found the closing quote
                else current.append(c);
            } else if (c == '"' || c == '\'') {
                inQuote = c; // start of a quoted section
            } else if (c == ' ' || c == '\t') {
                // whitespace outside quotes marks the end of a token
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }

        // flush the last token (in case the line doesn't end with whitespace)
        if (current.length() > 0) tokens.add(current.toString());
        return tokens.toArray(new String[0]);
    }
}
