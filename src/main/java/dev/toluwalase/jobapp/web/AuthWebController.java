package dev.toluwalase.jobapp.web;

import java.security.Principal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import dev.toluwalase.jobapp.domain.AppUser;
import dev.toluwalase.jobapp.domain.AppUserRepository;
import dev.toluwalase.jobapp.domain.JobCategory;
import dev.toluwalase.jobapp.service.ProfileService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Sign-in page rendering and account registration.
 * <p>
 * Credential checking for {@code POST /signin} and sign-out via {@code POST /signout}
 * are handled by Spring Security (see {@code SecurityConfig}); this controller renders
 * the pages and, after registration, signs the new user in programmatically.
 */
@Controller
public class AuthWebController {

    private static final Logger log = LoggerFactory.getLogger(AuthWebController.class);

    static final int MIN_PASSWORD_LENGTH = 8;

    private final AppUserRepository userRepository;
    private final ProfileService profileService;
    private final PasswordEncoder passwordEncoder;
    private final UserDetailsService userDetailsService;
    private final SecurityContextRepository securityContextRepository;
    private final boolean demoAccountEnabled;

    public AuthWebController(AppUserRepository userRepository,
                             ProfileService profileService,
                             PasswordEncoder passwordEncoder,
                             UserDetailsService userDetailsService,
                             SecurityContextRepository securityContextRepository,
                             @Value("${app.demo-data.enabled:false}") boolean demoAccountEnabled) {
        this.userRepository = userRepository;
        this.profileService = profileService;
        this.passwordEncoder = passwordEncoder;
        this.userDetailsService = userDetailsService;
        this.securityContextRepository = securityContextRepository;
        this.demoAccountEnabled = demoAccountEnabled;
    }

    /**
     * Renders the Sign In page. Redirects to /dashboard if already signed in.
     * Spring Security redirects here with {@code ?error} after a failed attempt
     * and with {@code ?logout} after signing out.
     */
    @GetMapping({"/signin", "/login"})
    public String showSignIn(@RequestParam(value = "error", required = false) String error,
                             @RequestParam(value = "logout", required = false) String logout,
                             Principal principal,
                             Model model) {
        if (principal != null) {
            return "redirect:/dashboard";
        }
        if (error != null) {
            model.addAttribute("errorMessage", "Invalid username or password. Please try again.");
        }
        if (logout != null) {
            model.addAttribute("successMessage", "You have been signed out successfully.");
        }
        model.addAttribute("demoAccountEnabled", demoAccountEnabled);
        return "signin";
    }

    /**
     * Renders the Sign Up registration page with industry specialization selection.
     */
    @GetMapping({"/signup", "/register"})
    public String showSignUp(Principal principal, Model model) {
        if (principal != null) {
            return "redirect:/dashboard";
        }
        model.addAttribute("categories", JobCategory.values());
        return "signup";
    }

    /**
     * Registers a new AppUser along with their initial MasterProfile and chosen
     * specialization, then signs them in.
     */
    @PostMapping({"/signup", "/register"})
    public String processSignUp(@RequestParam("username") String username,
                                @RequestParam("email") String email,
                                @RequestParam("password") String password,
                                @RequestParam("confirmPassword") String confirmPassword,
                                @RequestParam(value = "specialization", required = false) JobCategory specialization,
                                HttpServletRequest request,
                                HttpServletResponse response,
                                RedirectAttributes redirectAttributes,
                                Model model) {
        model.addAttribute("categories", JobCategory.values());

        // Usernames may not contain '@' so they can never collide with the email sign-in path.
        if (username == null || username.trim().length() < 3 || username.contains("@")) {
            model.addAttribute("errorMessage", "Username must be at least 3 characters long and cannot contain '@'.");
            populateForm(model, username, email, specialization);
            return "signup";
        }

        if (email == null || email.isBlank() || !email.contains("@") || !email.contains(".")) {
            model.addAttribute("errorMessage", "Please provide a valid email address.");
            populateForm(model, username, email, specialization);
            return "signup";
        }

        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            model.addAttribute("errorMessage",
                    "Password must be at least " + MIN_PASSWORD_LENGTH + " characters long.");
            populateForm(model, username, email, specialization);
            return "signup";
        }

        if (!password.equals(confirmPassword)) {
            model.addAttribute("errorMessage", "Passwords do not match. Please re-enter.");
            populateForm(model, username, email, specialization);
            return "signup";
        }

        String cleanUsername = username.trim();
        String cleanEmail = email.trim().toLowerCase();

        if (userRepository.existsByUsername(cleanUsername)) {
            model.addAttribute("errorMessage", "Username '" + cleanUsername + "' is already taken. Please pick another.");
            populateForm(model, username, email, specialization);
            return "signup";
        }

        if (userRepository.existsByEmail(cleanEmail)) {
            model.addAttribute("errorMessage", "An account with email '" + cleanEmail + "' already exists.");
            populateForm(model, username, email, specialization);
            return "signup";
        }

        JobCategory category = (specialization != null) ? specialization : JobCategory.TECHNOLOGY;
        AppUser createdUser = profileService.createUserWithProfile(
                cleanUsername, cleanEmail, passwordEncoder.encode(password), category);

        signIn(createdUser.getUsername(), request, response);

        log.info("New candidate registered: username='{}', category='{}'", cleanUsername, category);
        redirectAttributes.addFlashAttribute("successMessage",
                "Account created successfully! Welcome to JobApp, " + createdUser.getUsername()
                        + ". Please fill in your CV details below to start tailoring applications.");
        return "redirect:/profile?onboarding=true";
    }

    private void signIn(String username, HttpServletRequest request, HttpServletResponse response) {
        UserDetails details = userDetailsService.loadUserByUsername(username);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                details, null, details.getAuthorities()));
        SecurityContextHolder.setContext(context);
        // Rotate the session ID on privilege change to prevent session fixation.
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        securityContextRepository.saveContext(context, request, response);
    }

    private void populateForm(Model model, String username, String email, JobCategory specialization) {
        model.addAttribute("username", username);
        model.addAttribute("email", email);
        model.addAttribute("selectedCategory", specialization);
    }
}
