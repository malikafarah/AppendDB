package appenddb.web;

import appenddb.AppendDB;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * One user's keys. Text is stored as "data:user:key" and an image as "image:user:key", so text can
 * never be mistaken for an image; a key lives under only one of the two. Every method takes the user
 * from the login session, never from the request, so nobody can name another user's data.
 */
@Service
class UserData {
    /** For an image, value is null and the picture is fetched separately. */
    record Item(String key, String value, Long secondsLeft, boolean image) {}

    record Picture(String type, byte[] bytes) {}

    private static final int MAX_KEY = 200;
    private static final int MAX_VALUE = 10_000;
    static final int MAX_IMAGE_BYTES = 2 * 1024 * 1024;
    /** Characters stored per user. Everything is held in memory, so one user must not take it all. */
    static final long QUOTA = 20L * 1024 * 1024;

    private final AppendDB db;

    UserData(AppendDB db) {
        this.db = db;
    }

    List<Item> list(String user) {
        String text = textPrefix(user);
        String image = imagePrefix(user);
        return db.keys().stream()
                .filter(stored -> stored.startsWith(text) || stored.startsWith(image))
                .map(stored -> stored.substring(stored.startsWith(text) ? text.length() : image.length()))
                .distinct()
                .sorted()
                .map(key -> find(user, key))
                .filter(Objects::nonNull) // expired since keys() was called
                .toList();
    }

    Item find(String user, String key) {
        String stored = textPrefix(user) + key;
        String value = db.get(stored);
        boolean image = value == null;
        if (image) {
            stored = imagePrefix(user) + key;
            if (!db.exists(stored)) {
                return null;
            }
        }
        Duration left = db.timeToLive(stored);
        return new Item(key, value, left == null ? null : (left.toMillis() + 999) / 1000, image);
    }

    /** The user's image under this key, or null. */
    Picture picture(String user, String key) {
        String base64 = db.get(imagePrefix(user) + key);
        if (base64 == null) {
            return null;
        }
        byte[] bytes = Base64.getDecoder().decode(base64);
        return new Picture(type(bytes), bytes);
    }

    /**
     * Creates or changes a key. An uploaded image wins over the text. Saving an image key with no new
     * file and no text keeps the picture, so that only its expiry can be changed. With no number of
     * seconds an existing expiry is kept, unless the user asked for it to be removed.
     *
     * @throws IllegalArgumentException with a message for the user
     */
    synchronized void save(String user, String key, String text, byte[] upload, Long seconds,
            boolean removeExpiry) {
        if (key.isEmpty() || key.length() > MAX_KEY || key.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("Key: 1 to " + MAX_KEY + " characters, no spaces");
        }
        if (seconds != null && (seconds <= 0 || seconds > 315_360_000)) {
            throw new IllegalArgumentException("Expiry: between 1 second and 10 years");
        }
        Item existing = find(user, key);
        boolean image = upload != null;
        String value;
        if (image) {
            if (upload.length > MAX_IMAGE_BYTES) {
                throw new IllegalArgumentException("Images can be at most 2 MB");
            }
            if (type(upload) == null) {
                throw new IllegalArgumentException("Only PNG, JPEG, GIF and WebP images can be stored");
            }
            value = Base64.getEncoder().encodeToString(upload);
        } else if (existing != null && existing.image() && text.isEmpty()) {
            image = true;
            value = db.get(imagePrefix(user) + key);
        } else {
            if (text.length() > MAX_VALUE) {
                throw new IllegalArgumentException("Value: at most " + MAX_VALUE + " characters");
            }
            value = text;
        }
        if (usedByOthers(user, key) + value.length() > QUOTA) {
            throw new IllegalArgumentException("Your storage is full (20 MB). Delete something first.");
        }

        String stored = (image ? imagePrefix(user) : textPrefix(user)) + key;
        String other = (image ? textPrefix(user) : imagePrefix(user)) + key;
        Duration expiry = null;
        if (seconds != null) {
            expiry = Duration.ofSeconds(seconds);
        } else if (!removeExpiry && existing != null) {
            // Also carries the expiry across when text replaces an image, or the other way round.
            expiry = db.timeToLive(existing.image() ? imagePrefix(user) + key : textPrefix(user) + key);
        }
        if (expiry == null) {
            db.set(stored, value);
        } else {
            db.set(stored, value, expiry);
        }
        db.delete(other);
    }

    void delete(String user, String key) {
        db.delete(textPrefix(user) + key);
        db.delete(imagePrefix(user) + key);
    }

    private long usedByOthers(String user, String key) {
        long used = 0;
        for (Item item : list(user)) {
            if (!item.key().equals(key)) {
                String value = item.image() ? db.get(imagePrefix(user) + item.key()) : item.value();
                used += item.key().length() + (value == null ? 0 : value.length());
            }
        }
        return used + key.length();
    }

    /** The image type, judged by the file's first bytes rather than its name. SVG can run scripts, so no. */
    private static String type(byte[] b) {
        if (starts(b, 0, 0x89, 'P', 'N', 'G')) {
            return "image/png";
        }
        if (starts(b, 0, 0xFF, 0xD8, 0xFF)) {
            return "image/jpeg";
        }
        if (starts(b, 0, 'G', 'I', 'F', '8')) {
            return "image/gif";
        }
        return starts(b, 0, 'R', 'I', 'F', 'F') && starts(b, 8, 'W', 'E', 'B', 'P') ? "image/webp" : null;
    }

    private static boolean starts(byte[] bytes, int at, int... expected) {
        byte[] wanted = new byte[expected.length];
        for (int i = 0; i < expected.length; i++) {
            wanted[i] = (byte) expected[i];
        }
        return bytes.length >= at + wanted.length
                && Arrays.equals(bytes, at, at + wanted.length, wanted, 0, wanted.length);
    }

    private static String textPrefix(String user) {
        return "data:" + user + ":";
    }

    private static String imagePrefix(String user) {
        return "image:" + user + ":";
    }
}
