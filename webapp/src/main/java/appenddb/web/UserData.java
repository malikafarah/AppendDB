package appenddb.web;

import appenddb.AppendDB;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * One user's keys: data:user:key for text, image:user:key for images.
 * user always comes from the session, never the request.
 */
@Service
class UserData {
    /** value is null for images (fetched separately). size = stored chars, roughly bytes in memory */
    record Item(String key, String value, Long secondsLeft, boolean image, int size) {
        public String sizeText() {
            return readableSize(image ? size * 3L / 4 : size); // base64 is 4 chars per 3 bytes
        }

        public String timeLeft() {
            return secondsLeft == null ? "" : readableTime(secondsLeft);
        }

        /** prefix before ':' or empty */
        public String collection() {
            int colon = key.indexOf(':');
            return colon > 0 && colon < key.length() - 1 ? key.substring(0, colon) : "";
        }

        /** key without the prefix */
        public String name() {
            return collection().isEmpty() ? key : key.substring(collection().length() + 1);
        }
    }

    record Picture(String type, byte[] bytes) {}

    private static final int MAX_KEY = 200;
    private static final int MAX_VALUE = 10_000;
    static final int MAX_IMAGE_BYTES = 2 * 1024 * 1024;
    /** per user quota, it's all in RAM */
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
                .filter(Objects::nonNull) // expired after keys()
                .toList();
    }

    Item find(String user, String key) {
        String stored = textPrefix(user) + key;
        String value = db.get(stored);
        String held = value;
        boolean image = value == null;
        if (image) {
            stored = imagePrefix(user) + key;
            held = db.get(stored);
            if (held == null) {
                return null;
            }
        }
        Duration left = db.timeToLive(stored);
        return new Item(key, value, left == null ? null : (left.toMillis() + 999) / 1000, image, held.length());
    }

    /** null if none */
    Picture picture(String user, String key) {
        String base64 = db.get(imagePrefix(user) + key);
        if (base64 == null) {
            return null;
        }
        byte[] bytes = Base64.getDecoder().decode(base64);
        return new Picture(type(bytes), bytes);
    }

    /**
     * create or edit. upload beats text. image with nothing new keeps the picture.
     * TTL stays unless a new one is given or it's removed
     * throws IllegalArgumentException with a user facing message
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
        long others = used(list(user).stream().filter(item -> !item.key().equals(key)).toList());
        if (others + key.length() + value.length() > QUOTA) {
            throw new IllegalArgumentException("Your storage is full (20 MB). Delete something first.");
        }

        String stored = (image ? imagePrefix(user) : textPrefix(user)) + key;
        String other = (image ? textPrefix(user) : imagePrefix(user)) + key;
        Duration expiry = null;
        if (seconds != null) {
            expiry = Duration.ofSeconds(seconds);
        } else if (!removeExpiry && existing != null) {
            // keeps TTL when switching text <-> image too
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

    /** returns how many were deleted */
    synchronized int deleteCollection(String user, String collection) {
        List<Item> members = list(user).stream()
                .filter(item -> !collection.isEmpty() && item.collection().equals(collection))
                .toList();
        members.forEach(item -> delete(user, item.key()));
        return members.size();
    }

    /** counts towards quota */
    static long used(List<Item> items) {
        return items.stream().mapToLong(item -> item.key().length() + item.size()).sum();
    }

    static String readableSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        return bytes < 1024 * 1024 ? bytes / 1024 + " KB"
                : String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024));
    }

    static String readableTime(long s) {
        if (s < 60) {
            return s + "s";
        }
        if (s < 3600) {
            return s / 60 + "m " + s % 60 + "s";
        }
        return s < 86400 ? s / 3600 + "h " + s % 3600 / 60 + "m" : s / 86400 + "d " + s % 86400 / 3600 + "h";
    }

    /** check magic bytes, not the name. no SVG (scripts) */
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
