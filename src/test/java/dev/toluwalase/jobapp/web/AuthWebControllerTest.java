package dev.toluwalase.jobapp.web;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.security.Principal;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.InternalResourceViewResolver;

import dev.toluwalase.jobapp.domain.AppUser;
import dev.toluwalase.jobapp.domain.AppUserRepository;
import dev.toluwalase.jobapp.domain.JobCategory;
import dev.toluwalase.jobapp.security.SecurityConfig;
import dev.toluwalase.jobapp.service.ProfileService;

/**
 * Controller slice tests for AuthWebController: page rendering and registration.
 * Credential checking and sign-out are Spring Security's job and are covered
 * end-to-end in {@code SecurityIntegrationTest}.
 */
@ExtendWith(MockitoExtension.class)
public class AuthWebControllerTest {

    private static final Principal SIGNED_IN = () -> "tolu";

    @Mock
    private AppUserRepository userRepository;

    @Mock
    private ProfileService profileService;

    @Mock
    private UserDetailsService userDetailsService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        AuthWebController controller = new AuthWebController(userRepository, profileService,
                new SecurityConfig(false).passwordEncoder(), userDetailsService,
                new HttpSessionSecurityContextRepository(), true);

        InternalResourceViewResolver viewResolver = new InternalResourceViewResolver();
        viewResolver.setPrefix("/templates/");
        viewResolver.setSuffix(".html");

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setViewResolvers(viewResolver)
                .build();
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("GET /signin renders signin view when unauthenticated")
    void testShowSignIn() throws Exception {
        mockMvc.perform(get("/signin"))
                .andExpect(status().isOk())
                .andExpect(view().name("signin"))
                .andExpect(model().attribute("demoAccountEnabled", true));
    }

    @Test
    @DisplayName("GET /signin?error shows the failed sign-in message")
    void testShowSignInAfterFailure() throws Exception {
        mockMvc.perform(get("/signin").param("error", ""))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("errorMessage"));
    }

    @Test
    @DisplayName("GET /signin?logout shows the signed-out message")
    void testShowSignInAfterLogout() throws Exception {
        mockMvc.perform(get("/signin").param("logout", ""))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("successMessage"));
    }

    @Test
    @DisplayName("GET /signin redirects to /dashboard when already authenticated")
    void testShowSignInAlreadyAuthenticated() throws Exception {
        mockMvc.perform(get("/signin").principal(SIGNED_IN))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"));
    }

    @Test
    @DisplayName("GET /signup renders signup view with industry categories")
    void testShowSignUp() throws Exception {
        mockMvc.perform(get("/signup"))
                .andExpect(status().isOk())
                .andExpect(view().name("signup"))
                .andExpect(model().attributeExists("categories"));
    }

    @Test
    @DisplayName("GET /signup redirects to /dashboard when already authenticated")
    void testShowSignUpAlreadyAuthenticated() throws Exception {
        mockMvc.perform(get("/signup").principal(SIGNED_IN))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"));
    }

    @Test
    @DisplayName("POST /signup creates user with a bcrypt hash, signs them in and redirects to onboarding")
    void testProcessSignUpSuccess() throws Exception {
        when(userRepository.existsByUsername("newuser")).thenReturn(false);
        when(userRepository.existsByEmail("newuser@example.com")).thenReturn(false);

        AppUser created = new AppUser("newuser", "newuser@example.com", "hash", "LOCAL", "ROLE_USER");
        created.setId(2L);
        when(profileService.createUserWithProfile(eq("newuser"), eq("newuser@example.com"), anyString(),
                eq(JobCategory.MARKETING)))
                .thenReturn(created);
        when(userDetailsService.loadUserByUsername("newuser"))
                .thenReturn(User.withUsername("newuser").password("x").roles("USER").build());

        MvcResult result = mockMvc.perform(post("/signup")
                .session(new MockHttpSession())
                .param("username", "newuser")
                .param("email", "newuser@example.com")
                .param("password", "secure123")
                .param("confirmPassword", "secure123")
                .param("specialization", "MARKETING"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/profile?onboarding=true"))
                .andExpect(flash().attributeExists("successMessage"))
                .andReturn();

        ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
        verify(profileService).createUserWithProfile(eq("newuser"), eq("newuser@example.com"), hash.capture(),
                eq(JobCategory.MARKETING));
        assertTrue(hash.getValue().startsWith("{bcrypt}"), "new accounts must get bcrypt hashes");

        SecurityContext saved = (SecurityContext) result.getRequest().getSession()
                .getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        assertNotNull(saved, "new user should be signed in");
        assertTrue(saved.getAuthentication().isAuthenticated());
    }

    @Test
    @DisplayName("POST /signup with short username fails validation")
    void testProcessSignUpShortUsername() throws Exception {
        assertSignUpRejected("ab", "ab@example.com", "secure123", "secure123");
    }

    @Test
    @DisplayName("POST /signup rejects usernames containing '@' (would collide with email sign-in)")
    void testProcessSignUpUsernameWithAt() throws Exception {
        assertSignUpRejected("victim@example.com", "attacker@example.com", "secure123", "secure123");
    }

    @Test
    @DisplayName("POST /signup rejects passwords shorter than 8 characters")
    void testProcessSignUpShortPassword() throws Exception {
        assertSignUpRejected("alexdev", "alex@example.com", "short7!", "short7!");
    }

    @Test
    @DisplayName("POST /signup with mismatched passwords fails validation")
    void testProcessSignUpPasswordMismatch() throws Exception {
        assertSignUpRejected("alexdev", "alex@example.com", "secure123", "different123");
    }

    @Test
    @DisplayName("POST /signup with duplicate username rejects registration")
    void testProcessSignUpDuplicateUsername() throws Exception {
        when(userRepository.existsByUsername("tolu")).thenReturn(true);
        assertSignUpRejected("tolu", "other@example.com", "secure123", "secure123");
    }

    private void assertSignUpRejected(String username, String email, String password, String confirm) throws Exception {
        mockMvc.perform(post("/signup")
                .param("username", username)
                .param("email", email)
                .param("password", password)
                .param("confirmPassword", confirm))
                .andExpect(status().isOk())
                .andExpect(view().name("signup"))
                .andExpect(model().attributeExists("errorMessage"));

        verify(profileService, never()).createUserWithProfile(any(), any(), any(), any());
    }
}
