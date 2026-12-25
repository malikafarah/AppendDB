package appenddb.web;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Who is signed in. The id names their data; the label is what the page shows.
 *
 * <p>A Google account's id starts with "g-", which a password username cannot contain, so the two
 * kinds of account can never share data. It uses Google's permanent number for the person, not the
 * email address, which can be given to someone else.
 */
record CurrentUser(String id, String label) {
    static CurrentUser of(Authentication login) {
        if (login.getPrincipal() instanceof OidcUser google) {
            String label = google.getEmail() != null ? google.getEmail() : "Google user";
            return new CurrentUser("g-" + google.getSubject(), label);
        }
        return new CurrentUser(login.getName(), login.getName());
    }
}
