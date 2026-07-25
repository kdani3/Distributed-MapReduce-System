package gr.tuc.distributed.cli.config;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties; // tells Jackson to skip unknown fields
                                                              // so loading an older session.json doesn't crash

/**
 * Represents the current user's login session.
 *
 * After a successful login, we serialize this to ~/.mapreduce/session.json
 * so the user stays logged in between commands without re-authenticating.
 * Jackson handles the JSON serialization/deserialization automatically
 * because all fields are public.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Session {

    public String baseUrl;    // the UI service URL, e.g. http://192.168.49.2:30080
    public String token;      // the JWT bearer token returned by Keycloak after login
    public String username;   // stored mainly to show in "whoami"
    public long   expiresAt;  // epoch milliseconds — when the JWT expires

    // these two are shortcuts: after uploading, we save the IDs here so
    // "mr submit" can reuse them without the user having to copy-paste
    public String lastDataId;
    public String lastCodeId;

    // checks if the token has already passed its expiry time
    public boolean isExpired() {
        return System.currentTimeMillis() >= expiresAt;
    }

    // returns remaining token lifetime as "MM:SS" — used in the whoami and login output
    public String remainingTime() {
        long secs = Math.max(0, (expiresAt - System.currentTimeMillis()) / 1000);
        return String.format("%02d:%02d", secs / 60, secs % 60);
    }
}
