package gr.tuc.distributed.cli.command;

import gr.tuc.distributed.cli.api.ApiClient;
import gr.tuc.distributed.cli.api.ApiException;
import gr.tuc.distributed.cli.util.Out;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.util.concurrent.Callable;

/**
 * Interactively registers a new user account.
 *
 * Walks the user through picking a username (with a live availability check)
 * and choosing a password (with confirmation). This command requires a real
 * terminal because it needs to prompt multiple times and hide password input.
 */
@Command(name = "register", description = "Create a new account.")
public class RegisterCommand implements Callable<Integer> {

    @Option(names = {"--url", "-u"},
            description = "Base URL of the UI service.",
            defaultValue = "http://192.168.49.2:30080")
    String url;

    @Override
    public Integer call() {
        var console = System.console();
        if (console == null) {
            Out.err("Interactive console required. Use the web UI for registration.");
            return 1;
        }

        var api = new ApiClient();

        // ── Username loop ──────────────────────────────────────────────
        // keep asking until the user picks a valid, available username
        String username;
        while (true) {
            username = console.readLine("Username (min 3 chars): ").trim().toLowerCase();
            if (username.length() < 3) {
                Out.warn("At least 3 characters required.");
                continue;
            }

            // check availability before we even try to register
            Out.print("  Checking availability… ");
            try {
                boolean available = api.isUsernameAvailable(url, username);
                if (available) {
                    Out.println("\r  \u001B[32m✓ Available\u001B[0m                ");
                    break; // good to go
                } else {
                    Out.println("\r  \u001B[31m✗ Already taken\u001B[0m           ");
                    // loop again to let the user pick a different name
                }
            } catch (ApiException e) {
                // if the check fails we still try to register — the server will reject duplicates
                Out.warn("Could not check: " + e.getMessage() + " — continuing anyway.");
                break;
            }
        }

        // ── Email ──────────────────────────────────────────────────────
        String email;
        while (true) {
            email = console.readLine("Email: ").trim().toLowerCase();
            if (email.isEmpty() || !email.contains("@")) {
                Out.warn("Please enter a valid email address.");
                continue;
            }
            break;
        }

        // ── Name ───────────────────────────────────────────────────────
        String firstName = console.readLine("First Name: ").trim();
        String lastName  = console.readLine("Last Name:  ").trim();

        // ── Password loop ──────────────────────────────────────────────
        // keep asking until the user types the same password twice
        String password;
        while (true) {
            char[] pw1 = console.readPassword("Password (min 6 chars): ");
            if (pw1.length < 6) {
                Out.warn("At least 6 characters required.");
                continue;
            }
            char[] pw2 = console.readPassword("Confirm password:       ");
            if (!new String(pw1).equals(new String(pw2))) {
                Out.warn("Passwords do not match. Try again.");
                continue;
            }
            password = new String(pw1);
            break;
        }

        // ── Submit registration ────────────────────────────────────────
        try {
            api.register(url, username, password, email, firstName, lastName);
            Out.ok("Account created. You can now log in:  mr login --url " + url);
            return 0;
        } catch (ApiException e) {
            if (e.getStatusCode() == 409) {
                // race condition — someone else grabbed the name between our check and the submit
                Out.err("Username was taken by the time we submitted. Try a different one.");
            } else {
                Out.err("Registration failed: " + e.getMessage());
            }
            return 1;
        }
    }
}
