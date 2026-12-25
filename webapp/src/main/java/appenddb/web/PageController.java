package appenddb.web;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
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
    String keys(Authentication login,
            @RequestParam(name = "in", required = false, defaultValue = "") String open,
            @RequestParam(required = false, defaultValue = "") String q,
            @RequestParam(required = false, defaultValue = "") String type,
            @RequestParam(required = false, defaultValue = "") String sort, Model model) {
        CurrentUser user = CurrentUser.of(login);
        List<UserData.Item> all = data.list(user.id()); // already sorted by key
        Map<String, Long> collections = all.stream().filter(item -> !item.collection().isEmpty())
                .collect(Collectors.groupingBy(UserData.Item::collection, TreeMap::new, Collectors.counting()));
        String shown = collections.containsKey(open) ? open : ""; // a collection ends with its last key
        String wanted = q.trim().toLowerCase(Locale.ROOT);

        Comparator<UserData.Item> order = switch (sort) {
            case "expiring" -> Comparator.comparingLong(
                    item -> item.secondsLeft() == null ? Long.MAX_VALUE : item.secondsLeft());
            case "largest" -> Comparator.comparingInt((UserData.Item item) -> item.size()).reversed();
            default -> Comparator.comparing(UserData.Item::key);
        };
        List<UserData.Item> items = all.stream()
                .filter(item -> shown.isEmpty() || item.collection().equals(shown))
                .filter(item -> switch (type) {
                    case "text" -> !item.image();
                    case "image" -> item.image();
                    case "expiring" -> item.secondsLeft() != null;
                    default -> true;
                })
                // Searches key names and text values, not the encoded bytes of images.
                .filter(item -> item.key().toLowerCase(Locale.ROOT).contains(wanted)
                        || (!item.image() && item.value().toLowerCase(Locale.ROOT).contains(wanted)))
                .sorted(order)
                .toList();

        model.addAttribute("user", user.label());
        model.addAttribute("total", all.size());
        model.addAttribute("collections", collections);
        model.addAttribute("open", shown);
        model.addAttribute("q", q.trim());
        model.addAttribute("type", type);
        model.addAttribute("sort", sort);
        model.addAttribute("items", items);
        return "keys";
    }

    /** The form, empty for a new key or filled in to edit one. */
    @GetMapping("/new")
    String editor(Authentication login, @RequestParam(required = false) String edit, Model model) {
        CurrentUser user = CurrentUser.of(login);
        UserData.Item editing = edit == null ? null : data.find(user.id(), edit);
        model.addAttribute("user", user.label());
        model.addAttribute("editing", editing);
        model.addAttribute("open", "");
        model.addAttribute("collections", data.list(user.id()).stream()
                .map(UserData.Item::collection).filter(name -> !name.isEmpty())
                .collect(Collectors.toCollection(TreeSet::new)));
        return "edit";
    }

    @PostMapping("/save")
    String save(Authentication login, @RequestParam String key, @RequestParam String value,
            @RequestParam(required = false) String seconds,
            @RequestParam(defaultValue = "false") boolean removeExpiry,
            @RequestParam(required = false) MultipartFile image,
            @RequestParam(required = false, defaultValue = "") String collection,
            RedirectAttributes redirect) throws IOException {
        String group = collection.trim();
        try {
            if (!group.isEmpty()) {
                if (group.contains(":") || key.isEmpty()) {
                    throw new IllegalArgumentException("A collection name cannot contain ':', and needs a key");
                }
                key = group + ":" + key;
            }
            Long number = seconds == null || seconds.isBlank() ? null : Long.valueOf(seconds.trim());
            byte[] upload = image == null || image.isEmpty() ? null : image.getBytes();
            data.save(CurrentUser.of(login).id(), key, value, upload, number, removeExpiry);
            redirect.addFlashAttribute("message", "Saved " + key);
            int colon = key.indexOf(':');
            if (colon > 0) {
                redirect.addAttribute("in", key.substring(0, colon)); // show where it went
            }
        } catch (NumberFormatException e) {
            redirect.addFlashAttribute("error", "Expiry must be a whole number of seconds");
            return "redirect:/new";
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            return "redirect:/new";
        }
        return "redirect:/";
    }

    @PostMapping("/delete-collection")
    String deleteCollection(Authentication login, @RequestParam String collection, RedirectAttributes redirect) {
        int deleted = data.deleteCollection(CurrentUser.of(login).id(), collection);
        redirect.addFlashAttribute("message", "Deleted " + collection + " (" + deleted + " keys)");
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
