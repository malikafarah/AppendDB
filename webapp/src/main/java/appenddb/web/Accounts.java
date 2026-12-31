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

/** stored as user:name -> password hash */
@Service
class Accounts implements UserDetailsService {
    /** no ':' so one user's keys can't match another's */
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
     * synchronized so two people can't grab the same name
     * throws IllegalArgumentException with a user facing message
     */
    synchronized void register(String username, String password) {
        String name = username.toLowerCase(Locale.ROOT);
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Username: 3 to 32 letters, digits or underscores");
        }
        // bcrypt ignores past 72 bytes
        if (password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Password: at least 8 characters and at most 72 bytes");
        }
        if (db.exists("user:" + name)) {
            throw new IllegalArgumentException("That username is taken");
        }
        db.set("user:" + name, encoder.encode(password));
    }
}
