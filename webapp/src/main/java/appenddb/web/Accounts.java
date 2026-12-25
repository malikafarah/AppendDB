package appenddb.web;

import appenddb.AppendDB;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** Accounts live in the database as "user:name" with a password hash, never the password. */
@Service
class Accounts implements UserDetailsService {
    /** No ':' allowed, which is what keeps one user's data keys from ever matching another's. */
    private static final Pattern NAME = Pattern.compile("[a-z0-9_]{3,32}");

    private final AppendDB db;
    private final PasswordEncoder encoder;

    Accounts(AppendDB db, PasswordEncoder encoder) {
        this.db = db;
        this.encoder = encoder;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        String name = username.toLowerCase(Locale.ROOT);
        String hash = NAME.matcher(name).matches() ? db.get("user:" + name) : null;
        if (hash == null) {
            throw new UsernameNotFoundException("no such user");
        }
        return User.withUsername(name).password(hash).roles("USER").build();
    }

    /**
     * Creates an account. Synchronized so two people cannot claim one name at the same moment.
     *
     * @throws IllegalArgumentException with a message for the user if it cannot be created
     */
    synchronized void register(String username, String password) {
        String name = username.toLowerCase(Locale.ROOT);
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Username: 3 to 32 letters, digits or underscores");
        }
        // BCrypt reads no more than 72 bytes.
        if (password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Password: at least 8 characters and at most 72 bytes");
        }
        if (db.exists("user:" + name)) {
            throw new IllegalArgumentException("That username is taken");
        }
        db.set("user:" + name, encoder.encode(password));
    }
}
