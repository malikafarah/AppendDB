package appenddb.web;

import appenddb.AppendDB;
import java.time.Duration;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * One user's keys, stored as "data:user:key". Every method takes the user from the login session,
 * never from the request, so nobody can name another user's data.
 */
@Service
class UserData {
    record Item(String key, String value, Long secondsLeft) {}

    private static final int MAX_KEY = 200;
    private static final int MAX_VALUE = 10_000;

    private final AppendDB db;

    UserData(AppendDB db) {
        this.db = db;
    }

    List<Item> list(String user) {
        String prefix = prefix(user);
        return db.keys().stream()
                .filter(stored -> stored.startsWith(prefix))
                .map(stored -> find(user, stored.substring(prefix.length())))
                .filter(item -> item != null) // expired since keys() was called
                .toList();
    }

    Item find(String user, String key) {
        String value = db.get(prefix(user) + key);
        if (value == null) {
            return null;
        }
        Duration left = db.timeToLive(prefix(user) + key);
        return new Item(key, value, left == null ? null : (left.toMillis() + 999) / 1000);
    }

    /**
     * Creates or changes a key. With no number of seconds an existing expiry is kept, unless the
     * user asked for it to be removed.
     *
     * @throws IllegalArgumentException with a message for the user
     */
    void save(String user, String key, String value, Long seconds, boolean removeExpiry) {
        if (key.isEmpty() || key.length() > MAX_KEY || key.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("Key: 1 to " + MAX_KEY + " characters, no spaces");
        }
        if (value.length() > MAX_VALUE) {
            throw new IllegalArgumentException("Value: at most " + MAX_VALUE + " characters");
        }
        String stored = prefix(user) + key;
        if (seconds != null) {
            if (seconds <= 0 || seconds > 315_360_000) {
                throw new IllegalArgumentException("Expiry: between 1 second and 10 years");
            }
            db.set(stored, value, Duration.ofSeconds(seconds));
        } else if (removeExpiry || !db.replaceValue(stored, value)) {
            db.set(stored, value);
        }
    }

    void delete(String user, String key) {
        db.delete(prefix(user) + key);
    }

    private static String prefix(String user) {
        return "data:" + user + ":";
    }
}
