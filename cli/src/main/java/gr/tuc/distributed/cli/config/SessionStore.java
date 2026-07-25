package gr.tuc.distributed.cli.config;

import com.fasterxml.jackson.databind.ObjectMapper; // Jackson — reads/writes Java objects as JSON

import java.io.IOException;
import java.nio.file.Files; // NIO Files for creating directories, checking existence, deleting
import java.nio.file.Path;
import java.util.Optional;  // Optional lets callers decide what to do when there's no session,
                             // instead of returning null or throwing immediately

/**
 * Handles reading and writing the session file on disk.
 *
 * The session is stored at ~/.mapreduce/session.json. Saving it after login
 * means the user doesn't have to re-authenticate every time they run a command.
 *
 * All methods are static — there's no reason to instantiate this class.
 */
public class SessionStore {

    // store the file in a hidden folder inside the user's home directory
    private static final Path SESSION_FILE =
            Path.of(System.getProperty("user.home"), ".mapreduce", "session.json");

    // one shared ObjectMapper instance — creating it is expensive so we reuse it
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * Tries to load the session from disk.
     * Returns empty if the file doesn't exist or if the JSON is corrupt/unreadable.
     */
    public static Optional<Session> load() {
        if (!Files.exists(SESSION_FILE)) return Optional.empty();
        try {
            return Optional.of(MAPPER.readValue(SESSION_FILE.toFile(), Session.class));
        } catch (IOException e) {
            // if the file is corrupt we just treat it as "not logged in"
            return Optional.empty();
        }
    }

    /**
     * Writes the session to disk using pretty-printed JSON.
     * Creates the parent directory (~/.mapreduce/) if it doesn't exist yet.
     */
    public static void save(Session session) throws IOException {
        Files.createDirectories(SESSION_FILE.getParent()); // make sure the folder exists
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(SESSION_FILE.toFile(), session);
    }

    // deletes the session file — called by "logout"
    public static void clear() throws IOException {
        Files.deleteIfExists(SESSION_FILE);
    }

    /**
     * Loads the session and throws if the user isn't logged in or the token expired.
     *
     * We throw an exception here instead of calling System.exit() so that the
     * interactive shell can catch the error, print it, and keep running instead
     * of killing the whole process.
     */
    public static Session require() {
        Optional<Session> opt = load();
        if (opt.isEmpty()) {
            throw new IllegalStateException("Not logged in. Run:  login --url <base-url>");
        }
        Session s = opt.get();
        if (s.isExpired()) {
            throw new IllegalStateException("Session expired. Run:  login");
        }
        return s;
    }
}
