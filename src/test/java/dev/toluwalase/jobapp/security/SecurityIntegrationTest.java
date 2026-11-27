package dev.toluwalase.jobapp.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import dev.toluwalase.jobapp.domain.AppUser;
import dev.toluwalase.jobapp.domain.AppUserRepository;
import dev.toluwalase.jobapp.domain.ApplicationKit;
import dev.toluwalase.jobapp.domain.ApplicationKitRepository;
import dev.toluwalase.jobapp.domain.JobCategory;
import dev.toluwalase.jobapp.domain.MasterProfile;
import dev.toluwalase.jobapp.domain.ProfileItem;
import dev.toluwalase.jobapp.domain.ProfileItemRepository;
import dev.toluwalase.jobapp.service.JobScraperService;
import dev.toluwalase.jobapp.service.ProfileService;

/**
 * End-to-end tests of the real Spring Security filter chain against the seeded demo
 * data ({@code tolu} owns the seeded kits and profile items). A second account,
 * {@code mallory}, plays the attacker in the cross-user tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SecurityIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private AppUserRepository userRepository;
    @Autowired private ApplicationKitRepository kitRepository;
    @Autowired private ProfileItemRepository itemRepository;
    @Autowired private ProfileService profileService;
    @Autowired private PasswordEncoder passwordEncoder;

    /** Never hit the real job boards from tests. */
    @MockitoBean private JobScraperService jobScraperService;

    private ApplicationKit toluKit;

    @BeforeEach
    void setUp() {
        if (!userRepository.existsByUsername("mallory")) {
            profileService.createUserWithProfile("mallory", "mallory@example.com",
                    passwordEncoder.encode("mallory-pass-1"), JobCategory.TECHNOLOGY);
        }
        Long toluId = userRepository.findByUsername("tolu").orElseThrow().getId();
        toluKit = kitRepository.findByUserIdOrderByUpdatedAtDesc(toluId).getFirst();
    }

    // ---- Anonymous access -------------------------------------------------------

    @Test
    @DisplayName("Anonymous page requests are redirected to sign-in")
    void anonymousPagesRedirectToSignIn() throws Exception {
        for (String path : new String[] {"/dashboard", "/jobs", "/profile", "/kits/" + toluKit.getId() + "/edit"}) {
            mockMvc.perform(get(path))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/signin"));
        }
    }

    @Test
    @DisplayName("Anonymous API requests get 401, not the demo user's data")
    void anonymousApiIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/profile")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/kits/" + toluKit.getId())).andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/v1/kits/" + toluKit.getId()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tailoredCvContent\":\"pwned\"}"))
                .andExpect(status().isUnauthorized());

        assertThat(kitRepository.findById(toluKit.getId()).orElseThrow().getTailoredCvContent())
                .isNotEqualTo("pwned");
    }

    @Test
    @DisplayName("Public pages and the health check stay reachable")
    void publicEndpointsAreOpen() throws Exception {
        mockMvc.perform(get("/signin")).andExpect(status().isOk());
        mockMvc.perform(get("/signup")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mockMvc.perform(get("/")).andExpect(redirectedUrl("/signin"));
    }

    // ---- Sign-in / sign-out -----------------------------------------------------

    @Test
    @DisplayName("Sign-in works with username or email and lands on the dashboard")
    void signInWithUsernameOrEmail() throws Exception {
        mockMvc.perform(formLogin("/signin").user("mallory").password("mallory-pass-1"))
                .andExpect(authenticated().withUsername("mallory"))
                .andExpect(redirectedUrl("/dashboard"));

        // Email sign-in still yields the canonical username as the principal name.
        mockMvc.perform(formLogin("/signin").user("Mallory@Example.com").password("mallory-pass-1"))
                .andExpect(authenticated().withUsername("mallory"));
    }

    @Test
    @DisplayName("Wrong password and unknown user both fail with the same redirect")
    void signInFailures() throws Exception {
        mockMvc.perform(formLogin("/signin").user("mallory").password("wrong-password"))
                .andExpect(unauthenticated())
                .andExpect(redirectedUrl("/signin?error"));
        mockMvc.perform(formLogin("/signin").user("nobody").password("whatever-123"))
                .andExpect(unauthenticated())
                .andExpect(redirectedUrl("/signin?error"));
    }

    @Test
    @DisplayName("Sign-in POST without a CSRF token is rejected")
    void signInRequiresCsrf() throws Exception {
        mockMvc.perform(post("/signin").param("username", "mallory").param("password", "mallory-pass-1"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("A v1 PBKDF2 password still signs in and is re-hashed with bcrypt")
    void legacyPasswordIsUpgradedOnSignIn() throws Exception {
        if (!userRepository.existsByUsername("legacy-user")) {
            profileService.createUserWithProfile("legacy-user", "legacy@example.com",
                    new LegacyPbkdf2PasswordEncoder().encode("old-password-1"), JobCategory.MARKETING);
        }

        mockMvc.perform(formLogin("/signin").user("legacy-user").password("old-password-1"))
                .andExpect(authenticated().withUsername("legacy-user"));

        AppUser upgraded = userRepository.findByUsername("legacy-user").orElseThrow();
        assertThat(upgraded.getPasswordHash()).startsWith("{bcrypt}");
        assertThat(passwordEncoder.matches("old-password-1", upgraded.getPasswordHash())).isTrue();
    }

    @Test
    @DisplayName("Sign-out is a CSRF-protected POST")
    void signOut() throws Exception {
        mockMvc.perform(post("/signout").with(user("mallory")).with(csrf()))
                .andExpect(redirectedUrl("/signin?logout"));
        mockMvc.perform(post("/signout").with(user("mallory")))
                .andExpect(status().isForbidden());
    }

    // ---- Ownership --------------------------------------------------------------

    @Test
    @DisplayName("Another user's kit is invisible through every web and API route")
    void kitsAreScopedToTheirOwner() throws Exception {
        long id = toluKit.getId();
        mockMvc.perform(get("/kits/" + id + "/edit").with(user("mallory"))).andExpect(status().isNotFound());
        mockMvc.perform(get("/kits/" + id + "/pdf/cv").with(user("mallory"))).andExpect(status().isNotFound());
        mockMvc.perform(get("/kits/" + id + "/pdf/cover-letter").with(user("mallory"))).andExpect(status().isNotFound());
        mockMvc.perform(post("/kits/" + id + "/save").with(user("mallory")).with(csrf())
                        .param("tailoredCvContent", "pwned").param("tailoredCoverLetterContent", "pwned"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/kits/" + id).with(user("mallory"))).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/kits/" + id + "/pdf/cv").with(user("mallory"))).andExpect(status().isNotFound());
        mockMvc.perform(put("/api/v1/kits/" + id).with(user("mallory")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tailoredCvContent\":\"pwned\"}"))
                .andExpect(status().isNotFound());

        assertThat(kitRepository.findById(id).orElseThrow().getTailoredCvContent()).isNotEqualTo("pwned");

        // The owner still has access.
        mockMvc.perform(get("/kits/" + id + "/edit").with(user("tolu"))).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/kits/" + id).with(user("tolu"))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Submitting another user's item id when adding an item can't hijack that item")
    void profileItemIdsFromClientsAreIgnored() throws Exception {
        Long toluProfileId = profileService.getOrCreateProfile("tolu").getId();
        ProfileItem victim = itemRepository.findByProfileId(toluProfileId).getFirst();
        String originalTitle = victim.getTitle();

        mockMvc.perform(post("/profile/items/add").with(user("mallory")).with(csrf())
                        .param("id", victim.getId().toString())
                        .param("type", "PROJECT")
                        .param("title", "Hijacked"))
                .andExpect(redirectedUrl("/profile"));

        mockMvc.perform(post("/api/v1/profile/items").with(user("mallory")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":" + victim.getId() + ",\"type\":\"PROJECT\",\"title\":\"Hijacked\"}"))
                .andExpect(status().isCreated());

        ProfileItem after = itemRepository.findById(victim.getId()).orElseThrow();
        assertThat(after.getTitle()).isEqualTo(originalTitle);
        assertThat(after.getProfile().getId()).isEqualTo(toluProfileId);
    }

    @Test
    @DisplayName("Profile updates always target the signed-in user's own profile")
    void profileUpdateIgnoresSubmittedId() throws Exception {
        MasterProfile toluProfile = profileService.getOrCreateProfile("tolu");

        mockMvc.perform(post("/profile/update").with(user("mallory")).with(csrf())
                        .param("id", toluProfile.getId().toString())
                        .param("fullName", "Hijacked Name")
                        .param("specialization", "TECHNOLOGY"))
                .andExpect(status().is3xxRedirection());

        assertThat(profileService.getOrCreateProfile("tolu").getFullName()).isEqualTo(toluProfile.getFullName());
        assertThat(profileService.getOrCreateProfile("mallory").getFullName()).isEqualTo("Hijacked Name");
    }

    // ---- Kit generation and scraping --------------------------------------------

    @Test
    @DisplayName("Kit generation can't be triggered by GET (no CSRF protection on GET)")
    void kitGenerationRequiresPost() throws Exception {
        Long jobId = toluKit.getJobPosting().getId();
        mockMvc.perform(get("/kits/generate/" + jobId).with(user("mallory")))
                .andExpect(status().isMethodNotAllowed());
        mockMvc.perform(post("/kits/generate/" + jobId).with(user("mallory")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Only admins can trigger a marketplace scrape")
    void scrapeIsAdminOnly() throws Exception {
        mockMvc.perform(post("/jobs/scrape").with(user("mallory")).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/jobs/scrape").with(user("mallory")).with(csrf()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(jobScraperService);

        when(jobScraperService.triggerScrapeNow()).thenReturn(0);
        mockMvc.perform(post("/api/v1/jobs/scrape").with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isOk());
        verify(jobScraperService).triggerScrapeNow();
    }

    // ---- Rendered pages ---------------------------------------------------------

    @Test
    @DisplayName("Signed-in pages render, embed CSRF tokens, and hide admin-only controls")
    void pagesRenderWithCsrfTokens() throws Exception {
        mockMvc.perform(get("/dashboard").with(user("tolu")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"_csrf\"")));
        mockMvc.perform(get("/profile").with(user("tolu")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"_csrf\"")));
        mockMvc.perform(get("/kits/" + toluKit.getId() + "/edit").with(user("tolu")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"_csrf\"")));
        mockMvc.perform(get("/jobs").with(user("tolu")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("/jobs/scrape"))));
        mockMvc.perform(get("/jobs").with(user("tolu").roles("ADMIN", "USER")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/jobs/scrape")));
        mockMvc.perform(get("/signin"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"_csrf\"")));
    }
}
