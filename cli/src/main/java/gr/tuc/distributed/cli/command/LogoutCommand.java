package gr.tuc.distributed.cli.command;

import gr.tuc.distributed.cli.config.SessionStore;
import gr.tuc.distributed.cli.util.Out;
import picocli.CommandLine.Command;

import java.util.concurrent.Callable;

/**
 * Logs the user out by deleting the local session file.
 *
 * This doesn't actually invalidate the JWT on the server — it just removes
 * it from disk so future commands won't have a token to use. The token
 * will expire on its own after the server-side TTL.
 */
@Command(name = "logout", description = "Clear stored session.")
public class LogoutCommand implements Callable<Integer> {

    @Override
    public Integer call() {
        try {
            SessionStore.clear(); // deletes ~/.mapreduce/session.json
            Out.ok("Logged out.");
            return 0;
        } catch (Exception e) {
            Out.err("Could not clear session: " + e.getMessage());
            return 1;
        }
    }
}
