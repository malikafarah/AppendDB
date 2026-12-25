package appenddb.web;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
class PageController {
    private static final int MAX_SIGN_UPS = 10;

    private final Accounts accounts;
    private final UserData data;
    private final Attempts attempts;
    private final boolean google;

    PageController(Accounts accounts, UserData data, Attempts attempts,
            @Value("${GOOGLE_CLIENT_ID:}") String googleId, @Value("${GOOGLE_CLIENT_SECRET:}") String googleSecret) {
        this.accounts = accounts;
        this.data = data;
        this.attempts = attempts;
        this.google = !googleId.isBlank() && !googleSecret.isBlank();
    }

    @ModelAttribute("google")
    boolean google() {
        return google;
    }

    /** The project's landing page, linked from every page. */
    @ModelAttribute("landingUrl")
    String landingUrl(@Value("${appenddb.landing-url}") String url) {
        return url;
    }

    @GetMapping("/login")
    String login() {
        return "login";
    }

    @GetMapping("/register")
    String registerForm() {
        return "register";
    }

    @PostMapping("/register")
    String register(@RequestParam String username, @RequestParam String password, Model model,
            RedirectAttributes redirect, HttpServletRequest request) {
        String from = "register " + request.getRemoteAddr();
        try {
            if (attempts.reached(from, MAX_SIGN_UPS)) {
                throw new IllegalArgumentException("Too many new accounts from here. Try again later.");
            }
            accounts.register(username, password);
            attempts.add(from);
        } catch (IllegalArgumentException e) {
            model.addAttribute("error", e.getMessage());
            model.addAttribute("username", username);
            return "register";
        }
        redirect.addFlashAttribute("message", "Account created. Log in to continue.");
        return "redirect:/login";
    }

    @GetMapping("/")
    String keys(Authentication login, @RequestParam(required = false) String edit, Model model) {
        CurrentUser user = CurrentUser.of(login);
        model.addAttribute("user", user.label());
        model.addAttribute("items", data.list(user.id()));
        model.addAttribute("editing", edit == null ? null : data.find(user.id(), edit));
        return "keys";
    }

    @PostMapping("/save")
    String save(Authentication login, @RequestParam String key, @RequestParam String value,
            @RequestParam(required = false) String seconds,
            @RequestParam(defaultValue = "false") boolean removeExpiry,
            @RequestParam(required = false) MultipartFile image, RedirectAttributes redirect) throws IOException {
        try {
            Long number = seconds == null || seconds.isBlank() ? null : Long.valueOf(seconds.trim());
            byte[] upload = image == null || image.isEmpty() ? null : image.getBytes();
            data.save(CurrentUser.of(login).id(), key, value, upload, number, removeExpiry);
            redirect.addFlashAttribute("message", "Saved " + key);
        } catch (NumberFormatException e) {
            redirect.addFlashAttribute("error", "Expiry must be a whole number of seconds");
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/";
    }

    /** One of the signed-in user's own images; anyone else's key is simply not found. */
    @GetMapping("/image")
    ResponseEntity<byte[]> image(Authentication login, @RequestParam String key) {
        UserData.Picture picture = data.picture(CurrentUser.of(login).id(), key);
        return picture == null ? ResponseEntity.notFound().build()
                : ResponseEntity.ok().contentType(MediaType.parseMediaType(picture.type())).body(picture.bytes());
    }

    @PostMapping("/delete")
    String delete(Authentication login, @RequestParam String key, RedirectAttributes redirect) {
        data.delete(CurrentUser.of(login).id(), key);
        redirect.addFlashAttribute("message", "Deleted " + key);
        return "redirect:/";
    }
}
