package appenddb.web;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import appenddb.AppendDB;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"GOOGLE_CLIENT_ID=test-id", "GOOGLE_CLIENT_SECRET=test-secret"})
@AutoConfigureMockMvc
class WebAppTest {
    @Autowired MockMvc mvc;
    @Autowired AppendDB db;

    @DynamicPropertySource
    static void temporaryDatabase(DynamicPropertyRegistry registry) throws IOException {
        Path file = Files.createTempDirectory("webapp").resolve("test.log");
        registry.add("appenddb.data-file", file::toString);
    }

    private void register(String name, String password) throws Exception {
        mvc.perform(post("/register").with(csrf()).param("username", name).param("password", password));
    }

    private void save(String as, String key, String value) throws Exception {
        mvc.perform(post("/save").with(user(as)).with(csrf()).param("key", key).param("value", value));
    }

    @Test
    void pagesNeedALogin() throws Exception {
        mvc.perform(get("/")).andExpect(status().is3xxRedirection());
        mvc.perform(post("/save").with(csrf()).param("key", "k").param("value", "v"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void registerThenLogIn() throws Exception {
        register("Carol", "correct-horse");
        assertNotEquals("correct-horse", db.get("user:carol")); // only a hash is stored
        mvc.perform(formLogin().user("carol").password("correct-horse")).andExpect(authenticated());
        mvc.perform(formLogin().user("carol").password("wrong-password")).andExpect(unauthenticated());
    }

    @Test
    void aTakenNameKeepsItsPassword() throws Exception {
        register("dave", "first-password");
        register("DAVE", "second-password");
        mvc.perform(formLogin().user("dave").password("first-password")).andExpect(authenticated());
        mvc.perform(formLogin().user("dave").password("second-password")).andExpect(unauthenticated());
    }

    @Test
    void usersSeeAndDeleteOnlyTheirOwnKeys() throws Exception {
        save("alice", "secret", "alice-value");
        mvc.perform(get("/").with(user("alice"))).andExpect(content().string(Matchers.containsString("alice-value")));
        mvc.perform(get("/").with(user("bob"))).andExpect(content().string(Matchers.not(Matchers.containsString("alice-value"))));
        mvc.perform(get("/new?edit=secret").with(user("bob")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("alice-value"))));
        mvc.perform(post("/delete").with(user("bob")).with(csrf()).param("key", "secret"));
        assertEquals("alice-value", db.get("data:alice:secret"));
    }

    @Test
    void editingKeepsTheExpiry() throws Exception {
        mvc.perform(post("/save").with(user("erin")).with(csrf())
                .param("key", "temp").param("value", "one").param("seconds", "600"));
        save("erin", "temp", "two");
        assertEquals("two", db.get("data:erin:temp"));
        assertNotNull(db.timeToLive("data:erin:temp"));
    }

    @Test
    void neverRemovesTheExpiry() throws Exception {
        mvc.perform(post("/save").with(user("gina")).with(csrf())
                .param("key", "temp").param("value", "one").param("seconds", "600"));
        mvc.perform(post("/save").with(user("gina")).with(csrf())
                .param("key", "temp").param("value", "one").param("seconds", "").param("removeExpiry", "true"));
        assertNull(db.timeToLive("data:gina:temp"));
    }

    @Test
    void repeatedWrongPasswordsAreBlocked() throws Exception {
        register("henry", "right-password");
        for (int i = 0; i < SecurityConfig.MAX_FAILURES; i++) {
            mvc.perform(formLogin().user("henry").password("wrong-password")).andExpect(unauthenticated());
        }
        mvc.perform(formLogin().user("HENRY").password("right-password"))
                .andExpect(unauthenticated())
                .andExpect(redirectedUrl("/login?blocked"));
    }

    @Test
    void aGoogleUserGetsSeparateData() throws Exception {
        save("12345", "city", "password-account-value");
        var google = oidcLogin().idToken(token -> token.subject("12345").claim("email", "a@example.com"));
        mvc.perform(post("/save").with(google).with(csrf()).param("key", "city").param("value", "google-value"));
        assertEquals("google-value", db.get("data:g-12345:city"));
        assertEquals("password-account-value", db.get("data:12345:city"));
        mvc.perform(get("/").with(google))
                .andExpect(content().string(Matchers.containsString("a@example.com")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("password-account-value"))));
    }

    @Test
    void theGoogleButtonSendsPeopleToGoogle() throws Exception {
        mvc.perform(get("/login")).andExpect(content().string(Matchers.containsString("Continue with Google")));
        mvc.perform(get("/oauth2/authorization/google"))
                .andExpect(redirectedUrlPattern("https://accounts.google.com/**"));
    }

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 1, 2, 3};

    private void upload(String as, String key, byte[] bytes) throws Exception {
        mvc.perform(multipart("/save").file(new MockMultipartFile("image", "x.png", "image/png", bytes))
                .with(user(as)).with(csrf()).param("key", key).param("value", ""));
    }

    @Test
    void anImageIsReturnedOnlyToItsOwner() throws Exception {
        upload("ivan", "photo", PNG);
        mvc.perform(get("/image?key=photo").with(user("ivan")))
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(PNG));
        mvc.perform(get("/image?key=photo").with(user("judy"))).andExpect(status().isNotFound());
        mvc.perform(get("/image?key=photo")).andExpect(status().is3xxRedirection());
    }

    @Test
    void somethingThatIsNotAnImageIsRefused() throws Exception {
        upload("kim", "fake", "<svg onload=alert(1)>".getBytes());
        assertFalse(db.exists("image:kim:fake"));
    }

    @Test
    void aKeyHoldsTextOrAnImageNotBoth() throws Exception {
        save("lee", "thing", "words");
        upload("lee", "thing", PNG);
        assertFalse(db.exists("data:lee:thing"));
        save("lee", "thing", ""); // no new file and no text: the image stays
        assertTrue(db.exists("image:lee:thing"));
        save("lee", "thing", "words again");
        assertFalse(db.exists("image:lee:thing"));
        assertEquals("words again", db.get("data:lee:thing"));
    }

    @Test
    void storageIsLimitedPerUser() throws Exception {
        byte[] big = java.util.Arrays.copyOf(PNG, UserData.MAX_IMAGE_BYTES);
        for (int i = 0; i < 9; i++) {
            upload("mona", "big" + i, big);
        }
        assertTrue(db.exists("image:mona:big6"));
        assertFalse(db.exists("image:mona:big8"));
    }

    @Test
    void collectionsGroupKeysAndCanBeDeletedWhole() throws Exception {
        mvc.perform(post("/save").with(user("olga")).with(csrf())
                .param("collection", "shop").param("key", "city").param("value", "shop-city"));
        save("olga", "school:city", "school-city");
        save("olga", "loose", "loose-value");
        assertEquals("shop-city", db.get("data:olga:shop:city"));
        mvc.perform(get("/?in=shop").with(user("olga")))
                .andExpect(content().string(Matchers.containsString("shop-city")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("school-city"))));

        // Someone else deleting a collection of the same name touches nothing of olga's.
        mvc.perform(post("/delete-collection").with(user("pete")).with(csrf()).param("collection", "shop"));
        assertTrue(db.exists("data:olga:shop:city"));
        mvc.perform(post("/delete-collection").with(user("olga")).with(csrf()).param("collection", "shop"));
        assertFalse(db.exists("data:olga:shop:city"));
        assertTrue(db.exists("data:olga:school:city"));
        assertTrue(db.exists("data:olga:loose"));
    }

    @Test
    void theDashboardSearchesAndFilters() throws Exception {
        save("quin", "fruit", "mango-value");
        mvc.perform(post("/save").with(user("quin")).with(csrf())
                .param("key", "drink").param("value", "lassi-value").param("seconds", "600"));
        upload("quin", "picture", PNG);
        mvc.perform(get("/?q=MANGO").with(user("quin")))
                .andExpect(content().string(Matchers.containsString("mango-value")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("lassi-value"))));
        mvc.perform(get("/?type=expiring").with(user("quin")))
                .andExpect(content().string(Matchers.containsString("lassi-value")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("mango-value"))));
        mvc.perform(get("/?type=image&sort=largest").with(user("quin")))
                .andExpect(content().string(Matchers.containsString("/image?key=picture")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("mango-value"))));
    }

    @Test
    void theListAndTheFormAreSeparatePages() throws Exception {
        save("rosa", "note", "rosa-value");
        mvc.perform(get("/").with(user("rosa")))
                .andExpect(content().string(Matchers.containsString("rosa-value")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("name=\"seconds\""))));
        mvc.perform(get("/new").with(user("rosa")))
                .andExpect(content().string(Matchers.containsString("name=\"seconds\"")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("rosa-value"))));
        mvc.perform(get("/new?edit=note").with(user("rosa")))
                .andExpect(content().string(Matchers.containsString("rosa-value")));
    }

    @Test
    void valuesAreShownAsTextNotHtml() throws Exception {
        save("frank", "x", "<script>alert(1)</script>");
        mvc.perform(get("/").with(user("frank")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("<script>alert"))));
    }

    @Test
    void aFormWithoutItsTokenIsRefused() throws Exception {
        mvc.perform(post("/save").with(user("alice")).param("key", "k").param("value", "v"))
                .andExpect(status().isForbidden());
    }

    @Test
    void theDashboardOffersQuickAddAndCopy() throws Exception {
        save("sam", "notes", "a \"quoted\" link");
        mvc.perform(get("/").with(user("sam")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Quick add")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("data-value=\"a &quot;quoted&quot; link\"")));
    }
}
