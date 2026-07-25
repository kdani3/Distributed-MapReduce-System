package gr.tuc.distributed.cli.command;

import gr.tuc.distributed.cli.config.Session;
import gr.tuc.distributed.cli.config.SessionStore;
import gr.tuc.distributed.cli.util.Out;
import picocli.CommandLine.Command;

import java.util.Optional;
import java.util.concurrent.Callable;

/**
 * Shows information about the current login session.
 *
 * Useful for checking which user you're logged in as, which server you're
 * pointed at, how long the token has left, and which file IDs were last
 * uploaded (so you know what "mr submit" would use by default).
 */
@Command(name = "whoami", description = "Show current session info.")
public class WhoamiCommand implements Callable<Integer> {

    @Override
    public Integer call() {
        Optional<Session> opt = SessionStore.load();

        // not an error — just let the user know they need to log in
        if (opt.isEmpty()) {
            Out.info("Not logged in.");
            return 0;
        }

        Session s = opt.get();

        // %-12s left-aligns the label in a 12-char field so the values line up nicely
        Out.info(String.format("%-12s %s", "Username:", s.username));
        Out.info(String.format("%-12s %s", "URL:", s.baseUrl));

        if (s.isExpired()) {
            Out.warn("Session expired — run: mr login");
        } else {
            Out.info(String.format("%-12s %s remaining", "Token:", s.remainingTime()));
        }

        // show the cached file IDs if we have them — dimmed because they're secondary info
        if (s.lastDataId != null)
            Out.dim(String.format("%-12s %s", "Last data:", s.lastDataId));
        if (s.lastCodeId != null)
            Out.dim(String.format("%-12s %s", "Last code:", s.lastCodeId));

        return 0;
    }
}
