package appenddb.web;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * signed in user. id owns the data, label is shown on the page.
 *
 * <p>Google ids start with "g-" (not allowed in usernames) so the two never collide.
 * Uses Google's user number since emails can be reassigned.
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
