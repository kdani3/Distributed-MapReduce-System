package gr.tuc.distributed.cli.command;

import gr.tuc.distributed.cli.api.ApiClient;
import gr.tuc.distributed.cli.api.ApiException;
import gr.tuc.distributed.cli.config.Session;
import gr.tuc.distributed.cli.config.SessionStore;
import gr.tuc.distributed.cli.util.Out;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.util.concurrent.Callable; // Callable<Integer> lets the command return an exit code

/**
 * Logs the user in and saves the session token to disk.
 *
 * Sends credentials to the UI service, gets back a JWT, and writes it to
 * ~/.mapreduce/session.json so every subsequent command can use it without
 * the user having to log in again.
 *
 * If --username or --password are not provided on the command line,
 * the user is prompted for them interactively. The password prompt hides
 * the input (like sudo does) thanks to picocli's interactive = true.
 */
@Command(name = "login", description = "Log in and store session token.")
public class LoginCommand implements Callable<Integer> {

    @Option(names = {"--url", "-u"},
            description = "Base URL of the UI service (e.g. http://192.168.49.2:30080).",
            defaultValue = "http://192.168.49.2:30080")
    String url;

    @Option(names = {"--username", "-n"}, description = "Username (prompted if omitted).")
    String username;

    // interactive = true tells picocli to read the value securely from the console
    // arity = "0..1" means the flag can be used as --password or --password mypass
    @Option(names = {"--password", "-p"}, description = "Password (prompted if omitted).",
            interactive = true, arity = "0..1")
    char[] password;

    @Override
    public Integer call() {
        var console = System.console();

        // prompt for missing credentials — we need a real console for this
        if (username == null || username.isBlank()) {
            if (console == null) { Out.err("No console — pass --username"); return 1; }
            username = console.readLine("Username: ").trim();
        }
        if (password == null || password.length == 0) {
            if (console == null) { Out.err("No console — pass --password"); return 1; }
            password = console.readPassword("Password: "); // readPassword hides the input
        }

        try {
            var resp = new ApiClient().login(url, username, new String(password));

            // calculate the absolute expiry time in epoch millis
            long expiresAt = System.currentTimeMillis() + resp.expires_in() * 1000L;

            // if the user is re-logging into the same URL, keep the last uploaded file IDs
            // so "mr submit" still works without re-uploading
            var existing = SessionStore.load();
            Session s = new Session();
            s.baseUrl   = url;
            s.token     = resp.access_token();
            s.username  = username;
            s.expiresAt = expiresAt;
            if (existing.isPresent() && url.equals(existing.get().baseUrl)) {
                s.lastDataId = existing.get().lastDataId;
                s.lastCodeId = existing.get().lastCodeId;
            }
            SessionStore.save(s);

            Out.ok("Logged in as " + username + "  (token expires in " + s.remainingTime() + ")");
            return 0;
        } catch (ApiException e) {
            Out.err("Login failed: " + e.getMessage());
            return 1;
        } catch (Exception e) {
            Out.err("Error: " + e.getMessage());
            return 1;
        }
    }
}
